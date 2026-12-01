# scout_voip overlay

Patched copy of `tgcalls/group/GroupAudioCapturePostProcessor.{h,cpp}` (voice changer hook)
plus `VoicePitchShifter.{h,cpp}`. Upstream moved tgcalls into the submodule
`TMessagesProj/jni/tgcalls`, so we keep our changes here instead of editing the submodule.

- Based on TelegramMessenger/tgcalls @ 1398c1648f52666b3249111ec3c5b531946e41e4 (postprocessor identical to ccbb579)
- `scout_voip` MUST stay first in `target_include_directories(tgcalls ...)` so that
  `#include "group/GroupAudioCapturePostProcessor.h"` inside the submodule resolves to this copy
  (otherwise the class layout differs between translation units -> memory corruption).
- When upstream bumps the tgcalls submodule: diff the new
  `tgcalls/group/GroupAudioCapturePostProcessor.*` against the base commit above and re-apply the
  "Voice changer" block here, then update the commit hash.

## 1:1 call hooks (ScoutTgcallsPatch.cmake)

The 1:1 engines are patched at configure time, on copies in the build directory (the submodule stays untouched):

- `InstanceV2Impl.cpp`, `InstanceV2ReferenceImpl.cpp`: `VoiceChangerCapturePostProcessor` installed via `BuiltinAudioProcessingBuilder::SetCapturePostProcessing` (`scoutVoiceChangerBuildAudioProcessing(env)`). The v1 engine (MediaManager) and v2wasm were removed upstream in 13.4.0.
- `InstanceV2CompatImpl` is not registered on Android and is not patched.

Every anchor must match exactly once, otherwise CMake stops with an error. After a tgcalls bump, fix the anchors in `ScoutTgcallsPatch.cmake`.
