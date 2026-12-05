#pragma once

#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#include "Wav.h"

namespace fk {

enum class LoopMode : uint8_t {
  kNoLoop,          // play to the end, release cuts it short
  kOneShot,         // play to the end, ignore note-off
  kLoopContinuous,  // loop through the release
  kLoopSustain,     // loop while held, play out after release
};

/* One key/velocity region mapped to one sample — the SFZ <region>. */
struct Zone {
  std::shared_ptr<const SampleBuffer> sample;
  uint8_t loKey = 0, hiKey = 127;
  uint8_t loVel = 1, hiVel = 127;
  uint8_t rootKey = 60;
  float tuneCents = 0.f;
  float gain = 1.f;  // linear
  uint32_t offset = 0;
  uint32_t end = 0;  // 0: sample end
  LoopMode loopMode = LoopMode::kNoLoop;
  uint32_t loopStart = 0, loopEnd = 0;
  uint8_t seqLength = 1, seqPosition = 1;  // round robin
};

struct EnvDefaults {
  float attackMs = 2.f, decayMs = 1000.f, sustain = 1.f, releaseMs = 300.f;
};

/*
 * A playable multisample — what the Rompler calls a program and the Sampler
 * builds from one user file. Built on a control thread, handed to the audio
 * thread by pointer, and deleted back on a control thread (see Synth).
 */
struct SamplerProgram {
  std::string name;
  std::vector<Zone> zones;
  EnvDefaults env;
};

/* A sample stretched across the whole keyboard: the Sampler's starting point. */
std::unique_ptr<SamplerProgram> makeSingleSampleProgram(std::shared_ptr<const SampleBuffer> sample,
                                                        uint8_t rootKey);

}  // namespace fk
