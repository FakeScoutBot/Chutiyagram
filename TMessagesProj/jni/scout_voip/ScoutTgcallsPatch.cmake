# Voice changer hooks for the 1:1 call engines.
#
# tgcalls is a git submodule that we do not edit. Instead of keeping full copies of the engine sources (as is
# done for the small group postprocessor in scout_voip/group), the few lines we need are applied here, at
# configure time, to a copy of the original file placed in the build directory. Each anchor must match exactly
# once; if it does not (for example after the submodule was bumped) configuration stops with a clear error
# instead of silently shipping a build without the voice changer.
#
# Usage:
#   scout_patch_tgcalls_source(<source file> <out var> <Label> <mode>)
#     mode APM_BUILDER   : engines without a capture postprocessor, installs VoiceChangerCapturePostProcessor
#                          (the v1 InstanceImpl/MediaManager engine and v2wasm were removed upstream in 13.4.0)

set(SCOUT_PATCHED_DIR "${CMAKE_CURRENT_BINARY_DIR}/scout_patched")

# Replaces the one and only occurrence of ANCHOR in the text held by variable VAR.
function(scout_replace_once VAR ANCHOR REPLACEMENT LABEL)
    set(text "${${VAR}}")
    string(LENGTH "${ANCHOR}" anchorLength)
    string(LENGTH "${text}" textLength)
    string(REPLACE "${ANCHOR}" "" stripped "${text}")
    string(LENGTH "${stripped}" strippedLength)
    math(EXPR matches "(${textLength} - ${strippedLength}) / ${anchorLength}")
    if(NOT matches EQUAL 1)
        message(FATAL_ERROR "Scout voice changer: expected exactly 1 match for [${LABEL}] but found ${matches}. "
                "The tgcalls submodule changed; update scout_voip/ScoutTgcallsPatch.cmake.")
    endif()
    string(REPLACE "${ANCHOR}" "${REPLACEMENT}" text "${text}")
    set(${VAR} "${text}" PARENT_SCOPE)
endfunction()

function(scout_patch_tgcalls_source SOURCE OUT_VAR LABEL MODE)
    if(NOT EXISTS "${SOURCE}")
        message(FATAL_ERROR "Scout voice changer: ${SOURCE} not found (is the tgcalls submodule checked out?)")
    endif()
    file(READ "${SOURCE}" content)
    get_filename_component(sourceName "${SOURCE}" NAME)
    get_filename_component(sourceDir "${SOURCE}" DIRECTORY)

    if(MODE STREQUAL "APM_BUILDER")
        # Since the 13.4.0 upstream update the engines build their audio processing as
        # webrtc::BuiltinAudioProcessingBuilder().Build(env); the helper does the same Build(env) with the capture
        # post-processor already installed.
        scout_replace_once(content
            "webrtc::BuiltinAudioProcessingBuilder().Build("
            "tgcalls::scoutVoiceChangerBuildAudioProcessing("
            "${LABEL}: BuiltinAudioProcessingBuilder")
    else()
        message(FATAL_ERROR "Scout voice changer: unknown patch mode ${MODE}")
    endif()

    set(patched "${SCOUT_PATCHED_DIR}/${sourceName}")
    # #line keeps compiler diagnostics pointing at the original file.
    file(WRITE "${patched}" "#line 1 \"${SOURCE}\"\n#include \"scout_voip/VoiceChangerCapturePostProcessor.h\"\n#line 1 \"${SOURCE}\"\n${content}")
    # The copy lives in the build directory, so quoted includes that were relative to the original file
    # (for example #include \"InstanceV2Impl.h\") need the original directory on the search path.
    set_source_files_properties("${patched}" PROPERTIES INCLUDE_DIRECTORIES "${sourceDir}")
    # Re-run configure when the original file changes.
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${SOURCE}")
    set(${OUT_VAR} "${patched}" PARENT_SCOPE)
endfunction()
