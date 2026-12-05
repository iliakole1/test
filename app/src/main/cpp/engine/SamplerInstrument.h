#pragma once

/*
 * One sample engine, two faces:
 *
 *   Rompler  plays multisampled programs (SFZ packs from the APK or the
 *            user's library). The program brings its own envelope.
 *   Sampler  plays one sample the user picked, across the keyboard, with
 *            start point and loop region as live parameters.
 *
 * Built on the nts1 building blocks (ADSR, SVF) so it sits next to the
 * synth engines without a second DSP vocabulary.
 */

#include <array>
#include <atomic>
#include <cstdint>

#include "Instrument.h"
#include "SamplerProgram.h"
#include "adsr.h"
#include "svf.h"

namespace fk {

class SamplerInstrument : public Instrument {
 public:
  enum class Mode { kRompler, kSampler };

  enum ParamId {
    P_ATTACK = 0, P_DECAY, P_SUSTAIN, P_RELEASE,
    P_CUTOFF, P_RESO, P_VEL_CUTOFF, P_VELO, P_TUNE, P_VOICES,
    // Sampler only
    P_START, P_LOOP, P_LOOP_START, P_LOOP_END, P_ROOT,
    P_COUNT
  };

  static constexpr int kMaxVoices = 16;

  explicit SamplerInstrument(Mode mode);

  const char *name() const override { return mode_ == Mode::kRompler ? "Rompler" : "Sampler"; }
  const char *family() const override { return mode_ == Mode::kRompler ? "Rompler" : "Sampler"; }
  int paramCount() const override { return mode_ == Mode::kRompler ? P_START : P_COUNT; }
  const ParamInfo &param(int index) const override;

  void setParam(int index, int32_t value) override;
  void noteOn(uint8_t note, uint8_t velocity) override;
  void noteOff(uint8_t note) override;
  void allNotesOff() override;
  void setBend(float semitones) override { bend_ = semitones; }
  void setExpression(float x) override { expression_ = x; }
  void process(float *out, uint32_t frames) override;
  int activeVoices() const override;

  /* Audio thread: swap in a program, return the old one for the caller to
   * free on a control thread. Applies the program's envelope to the knobs. */
  const SamplerProgram *swapProgram(const SamplerProgram *next);
  const SamplerProgram *program() const { return program_; }

  /* Readable from the UI: name of the loaded program, or "" */
  const char *programName() const;

 private:
  struct Voice {
    const Zone *zone = nullptr;
    dsp::ADSR env;
    dsp::SVF filter;
    double pos = 0.0;
    float velocity = 0.f;
    float gain = 0.f;
    uint8_t note = 0;
    bool held = false;
    uint32_t age = 0;
    uint32_t start = 0, end = 0, loopStart = 0, loopEnd = 0;
    LoopMode loopMode = LoopMode::kNoLoop;
  };

  void apply(int index, int32_t value);
  Voice *allocate();
  void startVoice(Voice &v, const Zone &z, uint8_t note, uint8_t velocity);
  float cutoffHz(const Voice &v) const;

  Mode mode_;
  const SamplerProgram *program_ = nullptr;
  std::array<Voice, kMaxVoices> voices_{};
  int voiceCount_ = 12;
  uint32_t ageCounter_ = 0;
  uint32_t rrCounter_ = 0;

  float attackMs_ = 2.f, decayMs_ = 1000.f, sustain_ = 1.f, releaseMs_ = 300.f;
  float cutoff_ = 1.f, reso_ = 0.f, velCutoff_ = 0.3f, velSens_ = 0.7f;
  float tune_ = 0.f, bend_ = 0.f, expression_ = 0.f;
  float start_ = 0.f, loopStart_ = 0.f, loopEnd_ = 1.f;
  bool loopOn_ = false;
  int root_ = 60;
};

}  // namespace fk
