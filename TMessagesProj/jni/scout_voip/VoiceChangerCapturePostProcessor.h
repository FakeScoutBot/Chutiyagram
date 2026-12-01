#ifndef SCOUT_VOIP_VOICE_CHANGER_CAPTURE_POST_PROCESSOR_H
#define SCOUT_VOIP_VOICE_CHANGER_CAPTURE_POST_PROCESSOR_H

#include <cstddef>
#include <cstring>
#include <string>

#include "group/VoicePitchShifter.h"
#include <memory>

#include "api/audio/builtin_audio_processing_builder.h"
#include "modules/audio_processing/audio_buffer.h"
#include "modules/audio_processing/include/audio_processing.h"

namespace tgcalls {

// Capture-side APM post-processor that only applies the voice changer.
//
// It is installed into the 1:1 call engines that have no capture post-processor of their own
// (InstanceV2Impl, InstanceV2ReferenceImpl and the v2wasm pump). It sits at the same point of the pipeline as
// the group call hook: after echo cancellation / noise suppression, directly on the buffer WebRTC encodes.
//
// The toggle and the pitch are read from the shared VoiceChangerCallState on every 10 ms frame, so the slider
// works in the middle of a call. The processor runs on the single capture thread, as VoicePitchShifter requires.
class VoiceChangerCapturePostProcessor : public webrtc::CustomProcessing {
public:
    VoiceChangerCapturePostProcessor() = default;
    ~VoiceChangerCapturePostProcessor() override = default;

    void Initialize(int sample_rate_hz, int num_channels) override {
        (void) num_channels;
        _sampleRate = sample_rate_hz;
    }

    void Process(webrtc::AudioBuffer *buffer) override {
        if (buffer == nullptr || buffer->num_channels() < 1 || buffer->num_frames() == 0) {
            return;
        }
        VoiceChangerCallState &state = voiceChangerCallState();
        if (!state.enabled.load(std::memory_order_relaxed)) {
            if (_active) {
                _shifter.reset();
                _active = false;
            }
            return;
        }
        const size_t frames = buffer->num_frames();
        // The capture path always works on 10 ms frames, which gives the real rate even if Initialize() was
        // not called yet or the rate changed (the shifter restarts by itself when the rate changes).
        const int sampleRate = (int) (frames * 100);
        float *samples = buffer->channels()[0];
        _active = _shifter.process(samples, frames, sampleRate, state.semitones.load(std::memory_order_relaxed));
        if (_active) {
            for (size_t channel = 1; channel < buffer->num_channels(); channel++) {
                std::memcpy(buffer->channels()[channel], samples, frames * sizeof(float));
            }
        }
    }

    std::string ToString() const override {
        return "ScoutVoiceChanger";
    }

    void SetRuntimeSetting(webrtc::AudioProcessing::RuntimeSetting setting) override {
        (void) setting;
    }

private:
    VoicePitchShifter _shifter;
    bool _active = false;
    int _sampleRate = 0;
};

// Builds the builtin audio processing with the voice changer installed as capture post-processor.
// (BuiltinAudioProcessingBuilder is neither copyable nor movable, so it cannot be returned by value.)
inline auto scoutVoiceChangerBuildAudioProcessing(const webrtc::Environment &env) {
    webrtc::BuiltinAudioProcessingBuilder builder;
    builder.SetCapturePostProcessing(std::make_unique<VoiceChangerCapturePostProcessor>());
    return builder.Build(env);
}

} // namespace tgcalls

#endif
