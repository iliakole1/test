cmake_minimum_required(VERSION 3.22.1)
project(foldkeys C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(oboe REQUIRED CONFIG)

add_library(foldkeys SHARED
    engine/Synth.cpp
    engine/Instruments.cpp
    engine/SamplerInstrument.cpp
    engine/Sfz.cpp
    engine/Rhythm.cpp
    engine/Chords.cpp
    engine/Sequencer.cpp
    engine/Wav.cpp
    engine/FileSource.cpp
    third_party/stb/stb_vorbis.c
    android/AudioEngine.cpp
    android/jni_bridge.cpp)

target_include_directories(foldkeys PRIVATE
    engine
    third_party/nts1
    third_party/nts1/common)

# The nts1 DSP is single-precision by design; let the compiler keep it that way.
target_compile_options(foldkeys PRIVATE -O2 -ffast-math -fno-finite-math-only -Wall)
# stb_vorbis: third-party C, keep its warnings out of ours.
set_source_files_properties(third_party/stb/stb_vorbis.c PROPERTIES COMPILE_OPTIONS "-w")

target_link_libraries(foldkeys PRIVATE oboe::oboe android log)
