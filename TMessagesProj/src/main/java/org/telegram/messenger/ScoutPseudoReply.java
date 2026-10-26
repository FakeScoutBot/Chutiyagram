package org.telegram.messenger;

import android.text.TextUtils;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AyuGram style "pseudo reply" for messages that were deleted but are still kept locally.
 *
 * The server no longer has such a message, so a real reply to it cannot be sent. Instead the reply
 * is dropped and the text that goes out starts with a quote block:
 *
 *   [Name\n]quoted text (max 100 chars)   <- blockquote, name bold + mention
 *   the actual message / caption
 *
 * All the logic lives here; SendMessagesHelper.sendMessage only has a small hook.
 */
public final class ScoutPseudoReply {

    public static final int QUOTE_MAX_LENGTH = 100;
    private static final int ALBUM_CACHE_SIZE = 16;

    private ScoutPseudoReply() {
    }

    public static final class Result {
        public final String message;
        public final String caption;
        public final ArrayList<TLRPC.MessageEntity> entities;

        Result(String message, String caption, ArrayList<TLRPC.MessageEntity> entities) {
            this.message = message;
            this.caption = caption;
            this.entities = entities;
        }
    }

    /** Albums that already got their quote: only the first item of an album carries it. */
    private static final LinkedHashMap<String, Boolean> albumsDone = new LinkedHashMap<String, Boolean>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > ALBUM_CACHE_SIZE;
        }
    };

    /** True when a reply to this message must be turned into a pseudo reply. */
    public static boolean isApplicable(int account, MessageObject replyMsg, long peer) {
        if (replyMsg == null || replyMsg.messageOwner == null) {
            return false;
        }
        if (DialogObject.isEncryptedDialog(peer)) {
            return false;
        }
        if (replyMsg.deletedLocally) {
            return true;
        }
        int id = replyMsg.getId();
        return id > 0 && DeletedMessagesStore.getInstance(account).isDeleted(replyMsg.getDialogId(), id);
    }

    /**
     * Builds the new message/caption/entities. When nothing can be attached (sticker, empty text of the
     * replied message, repeated album item...) the inputs are returned unchanged. The caller drops the
     * real reply in every case.
     *
     * @param groupKey value of params["groupId"] (null when the message is not part of an album)
     */
    public static Result apply(int account, String message, String caption, TLRPC.TL_photo photo, TLRPC.TL_document document, String groupKey, long peer, ChatActivity.ReplyQuote quote, MessageObject replyMsg, ArrayList<TLRPC.MessageEntity> entities) {
        Result unchanged = new Result(message, caption, entities);
        if ("0".equals(groupKey)) {
            groupKey = null;
        }

        // 1. an album gets the quote only once
        if (!TextUtils.isEmpty(groupKey)) {
            synchronized (albumsDone) {
                if (albumsDone.containsKey(groupKey)) {
                    return unchanged;
                }
            }
        }

        // 2. nothing to attach the quote to
        boolean canCaption = photo != null || canHoldCaption(document);
        if (TextUtils.isEmpty(message) && TextUtils.isEmpty(caption) && !canCaption) {
            return unchanged;
        }

        // 3. text of the replied message
        if (isBlank(replyMsg.messageText)) {
            try {
                replyMsg.updateMessageText();
            } catch (Exception ignore) {
            }
            if (isBlank(replyMsg.messageText)) {
                return unchanged;
            }
        }
        String source = quote != null ? quote.getText() : null;
        if (TextUtils.isEmpty(source)) { // poll / todo quotes have no text
            source = replyMsg.messageText.toString();
        }

        // 4. header with the author. Not needed in a private chat with the same person.
        String name = "";
        if (!DialogObject.isUserDialog(peer) || Math.abs(replyMsg.getDialogId()) != Math.abs(peer)) {
            TLObject from = replyMsg.getFromPeerObject();
            if (from instanceof TLRPC.Chat) {
                name = ((TLRPC.Chat) from).title;
            } else if (from instanceof TLRPC.User) {
                TLRPC.User user = (TLRPC.User) from;
                name = ContactsController.formatName(user.first_name, user.last_name);
            }
            if (!TextUtils.isEmpty(name)) {
                name += "\n";
            } else {
                name = "";
            }
        }

        // 5. respect the length limits, the quote is shortened to fit instead of failing the send
        boolean useMessage = !TextUtils.isEmpty(message);
        boolean useCaption = !useMessage && !TextUtils.isEmpty(caption);
        String body = useMessage ? message : useCaption ? caption : "";
        int limit = useMessage ? MessagesController.getInstance(account).maxMessageLength : MessagesController.getInstance(account).getCaptionMaxLengthLimit();
        int separator = body.isEmpty() ? 0 : 1;
        int budget = limit - body.length() - separator - name.length();
        if (budget < 1) {
            return unchanged;
        }
        String quoteText = name + shortify(source, Math.min(QUOTE_MAX_LENGTH, budget));

        if (!TextUtils.isEmpty(groupKey)) {
            synchronized (albumsDone) {
                albumsDone.put(groupKey, Boolean.TRUE);
            }
        }

        // 6. compose
        int shift = 0;
        String newMessage = message;
        String newCaption = caption;
        if (useMessage) {
            newMessage = quoteText + "\n" + message;
            shift = quoteText.length() + 1;
        } else if (useCaption) {
            newCaption = quoteText + "\n" + caption;
            shift = quoteText.length() + 1;
        } else {
            newCaption = quoteText;
        }

        ArrayList<TLRPC.MessageEntity> list = entities != null ? entities : new ArrayList<>();
        shiftEntities(list, shift);

        // 7. entities (all at offset 0). Lengths of bold/mention include the "\n" like AyuGram does.
        int nameLength = name.length();
        if (nameLength > 0) {
            TLRPC.TL_messageEntityBold bold = new TLRPC.TL_messageEntityBold();
            bold.offset = 0;
            bold.length = nameLength;
            list.add(bold);

            // a mention is only possible for a real, known user (not for channels / anonymous admins)
            long senderId = replyMsg.getSenderId();
            if (senderId > 0) {
                TLRPC.User sender = MessagesController.getInstance(account).getUser(senderId);
                if (sender != null) {
                    TLRPC.TL_inputMessageEntityMentionName mention = new TLRPC.TL_inputMessageEntityMentionName();
                    mention.offset = 0;
                    mention.length = nameLength;
                    mention.user_id = MessagesController.getInstance(account).getInputUser(sender);
                    list.add(mention);
                }
            }
        }
        TLRPC.TL_messageEntityBlockquote blockquote = new TLRPC.TL_messageEntityBlockquote();
        blockquote.offset = 0;
        blockquote.length = quoteText.length();
        list.add(blockquote);

        return new Result(newMessage, newCaption, list);
    }

    private static boolean isBlank(CharSequence text) {
        return TextUtils.isEmpty(text) || "null".contentEquals(text);
    }

    /** Stickers, custom emoji, animated stickers and round videos cannot have a caption. */
    private static boolean canHoldCaption(TLRPC.Document document) {
        if (document == null) {
            return false;
        }
        if (MessageObject.isAnimatedStickerDocument(document, true)) {
            return false;
        }
        for (int i = 0; i < document.attributes.size(); i++) {
            TLRPC.DocumentAttribute attribute = document.attributes.get(i);
            if (attribute instanceof TLRPC.TL_documentAttributeSticker || attribute instanceof TLRPC.TL_documentAttributeCustomEmoji) {
                return false;
            }
            if (attribute instanceof TLRPC.TL_documentAttributeVideo && ((TLRPC.TL_documentAttributeVideo) attribute).round_message) {
                return false;
            }
        }
        return true;
    }

    /** At most {@code max} chars in total: longer text is cut and ends with an ellipsis. */
    static String shortify(String text, int max) {
        if (text == null) {
            return "";
        }
        if (text.length() <= max) {
            return text;
        }
        String cut = text.substring(0, Math.max(0, max - 1));
        if (!cut.isEmpty() && Character.isHighSurrogate(cut.charAt(cut.length() - 1))) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "\u2026";
    }

    static void shiftEntities(ArrayList<TLRPC.MessageEntity> entities, int shift) {
        if (shift == 0) {
            return;
        }
        for (int i = 0; i < entities.size(); i++) {
            entities.get(i).offset += shift;
        }
    }
}
