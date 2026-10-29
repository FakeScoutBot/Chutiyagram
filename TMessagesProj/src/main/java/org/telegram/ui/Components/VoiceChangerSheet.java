package org.telegram.ui.Components;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.VoiceChangerPitchCell;

/**
 * Live Voice Changer controls for a running call: the same toggle and pitch as in the Scout preferences.
 * Every change is pushed to the call engine immediately by {@link SharedConfig}, so it can be used mid-call.
 */
public final class VoiceChangerSheet {

    private VoiceChangerSheet() {
    }

    /** @param onChanged invoked after every change and when the sheet is dismissed, may be null */
    public static BottomSheet show(Context context, Runnable onChanged) {
        final int background = Theme.getColor(Theme.key_voipgroup_listViewBackgroundUnscrolled);
        final int textColor = Theme.getColor(Theme.key_voipgroup_nameText);
        final int hintColor = Theme.getColor(Theme.key_voipgroup_lastSeenText);

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(context);
        title.setText("Voice Changer");
        title.setTextColor(textColor);
        title.setTextSize(20);
        title.setTypeface(AndroidUtilities.bold());
        content.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT, 21, 18, 21, 4));

        FrameLayout toggleRow = new FrameLayout(context);
        TextView toggleLabel = new TextView(context);
        toggleLabel.setText("Change my voice in this call");
        toggleLabel.setTextColor(textColor);
        toggleLabel.setTextSize(16);
        toggleRow.addView(toggleLabel, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.CENTER_VERTICAL, 21, 0, 80, 0));
        Switch toggle = new Switch(context);
        toggle.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
        toggle.setChecked(SharedConfig.voiceChangerEnabled, false);
        toggleRow.addView(toggle, LayoutHelper.createFrame(37, 20, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 21, 0, 21, 0));
        content.addView(toggleRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56));

        VoiceChangerPitchCell pitchCell = new VoiceChangerPitchCell(context);
        pitchCell.setColors(0, textColor, hintColor);
        pitchCell.bind();
        content.addView(pitchCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView hint = new TextView(context);
        hint.setText("Negative values give a deeper voice, positive a higher one. Applied live and adds a small delay (about 50 ms) to what the other person hears.");
        hint.setTextColor(hintColor);
        hint.setTextSize(13);
        content.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT, 21, 4, 21, 18));

        toggleRow.setOnClickListener(v -> {
            SharedConfig.setVoiceChangerEnabled(!SharedConfig.voiceChangerEnabled);
            toggle.setChecked(SharedConfig.voiceChangerEnabled, true);
            pitchCell.bind();
            if (onChanged != null) {
                onChanged.run();
            }
        });

        BottomSheet sheet = new BottomSheet.Builder(context).setCustomView(content).create();
        sheet.setBackgroundColor(background);
        sheet.fixNavigationBar(background);
        sheet.setOnDismissListener(d -> {
            if (onChanged != null) {
                onChanged.run();
            }
        });
        sheet.show();
        return sheet;
    }
}
