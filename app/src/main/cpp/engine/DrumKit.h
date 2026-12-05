#pragma once

/*
 * The rhythm box's drums: eight analogue-style voices synthesised from
 * scratch, then pushed through the nts1 LoFi stage so they land somewhere
 * near a 1980s Casio rather than an 808. No samples.
 */

#include <array>
#include <cmath>
#include <cstdint>

#include "dsp_util.h"
#include "lofi.h"
#include "noise.h"
#include "svf.h"

namespace fk {

enum class Drum : uint8_t { kKick, kSnare, kClosedHat, kOpenHat, kRim, kTom, kCowbell, kCymbal, kCount };

class DrumKit {
 public:
  DrumKit() {
    noise_.seed(0x1234567u);
    hatHp_.setCutoff(7000.f, 0.2f);
    snareBp_.setCutoff(1800.f, 0.3f);
    cymHp_.setCutoff(5000.f, 0.1f);
    setLofi(0.45f);
  }

  void setLofi(float amount) { lofi_.setAmount(amount); }

  /* velocity 0..1 */
  void trigger(Drum d, float velocity) {
    Voice &v = voices_[static_cast<int>(d)];
    v.env = velocity;
    v.phase = 0.f;
    v.phase2 = 0.f;
    v.t = 0;
    if (d == Drum::kClosedHat) voices_[static_cast<int>(Drum::kOpenHat)].env = 0.f;  // hat choke
  }

  /* Adds into out. */
  void process(float *out, uint32_t frames) {
    for (uint32_t n = 0; n < frames; ++n) {
      float s = 0.f;
      const float white = noise_.next();
      s += kick();
      s += snare(white);
      s += hats(white);
      s += rim();
      s += tom();
      s += cowbell();
      s += cymbal(white);
      out[n] += lofi_.process(s * 0.55f);
    }
  }

  bool idle() const {
    for (const Voice &v : voices_)
      if (v.env > 1e-4f) return false;
    return true;
  }

 private:
  struct Voice {
    float env = 0.f, phase = 0.f, phase2 = 0.f;
    uint32_t t = 0;
  };
  Voice &v(Drum d) { return voices_[static_cast<int>(d)]; }

  static float decayCoef(float ms) { return expf(-1.f / (ms * 0.001f * dsp::kSampleRate)); }

  float kick() {
    Voice &k = v(Drum::kKick);
    if (k.env < 1e-4f) return 0.f;
    const float sec = k.t++ * dsp::kSampleRateRecip;
    const float hz = 48.f + 110.f * expf(-sec * 28.f);  // the pitch drop is the kick
    k.phase += hz * dsp::kSampleRateRecip;
    if (k.phase >= 1.f) k.phase -= 1.f;
    const float out = sinf(2.f * dsp::kPi * k.phase) * k.env;
    k.env *= kKickDecay;
    return out * 1.3f;
  }

  float snare(float white) {
    Voice &s = v(Drum::kSnare);
    if (s.env < 1e-4f) return 0.f;
    s.phase += 185.f * dsp::kSampleRateRecip;
    if (s.phase >= 1.f) s.phase -= 1.f;
    const float tone = sinf(2.f * dsp::kPi * s.phase) * s.env * s.env;
    const float out = (snareBp_.bandpass(white) * 1.6f + tone * 0.5f) * s.env;
    s.env *= kSnareDecay;
    return out;
  }

  float hats(float white) {
    Voice &c = v(Drum::kClosedHat);
    Voice &o = v(Drum::kOpenHat);
    if (c.env < 1e-4f && o.env < 1e-4f) return 0.f;
    const float hp = hatHp_.highpass(white);
    const float out = hp * (c.env + o.env) * 0.45f;
    c.env *= kClosedHatDecay;
    o.env *= kOpenHatDecay;
    return out;
  }

  float rim() {
    Voice &r = v(Drum::kRim);
    if (r.env < 1e-4f) return 0.f;
    r.phase += 1700.f * dsp::kSampleRateRecip;
    if (r.phase >= 1.f) r.phase -= 1.f;
    const float out = (r.phase < 0.5f ? 1.f : -1.f) * r.env * 0.35f;
    r.env *= kRimDecay;
    return out;
  }

  float tom() {
    Voice &t = v(Drum::kTom);
    if (t.env < 1e-4f) return 0.f;
    const float sec = t.t++ * dsp::kSampleRateRecip;
    t.phase += (110.f + 60.f * expf(-sec * 18.f)) * dsp::kSampleRateRecip;
    if (t.phase >= 1.f) t.phase -= 1.f;
    const float out = sinf(2.f * dsp::kPi * t.phase) * t.env;
    t.env *= kTomDecay;
    return out;
  }

  float cowbell() {
    Voice &b = v(Drum::kCowbell);
    if (b.env < 1e-4f) return 0.f;
    b.phase += 545.f * dsp::kSampleRateRecip;
    b.phase2 += 815.f * dsp::kSampleRateRecip;
    if (b.phase >= 1.f) b.phase -= 1.f;
    if (b.phase2 >= 1.f) b.phase2 -= 1.f;
    const float sq = (b.phase < 0.5f ? 1.f : -1.f) + (b.phase2 < 0.5f ? 1.f : -1.f);
    const float out = sq * b.env * 0.18f;
    b.env *= kCowbellDecay;
    return out;
  }

  float cymbal(float white) {
    Voice &c = v(Drum::kCymbal);
    if (c.env < 1e-4f) return 0.f;
    const float out = cymHp_.highpass(white) * c.env * 0.4f;
    c.env *= kCymbalDecay;
    return out;
  }

  const float kKickDecay = decayCoef(140.f);
  const float kSnareDecay = decayCoef(55.f);
  const float kClosedHatDecay = decayCoef(18.f);
  const float kOpenHatDecay = decayCoef(140.f);
  const float kRimDecay = decayCoef(9.f);
  const float kTomDecay = decayCoef(120.f);
  const float kCowbellDecay = decayCoef(70.f);
  const float kCymbalDecay = decayCoef(450.f);

  std::array<Voice, static_cast<int>(Drum::kCount)> voices_{};
  dsp::Noise noise_;
  dsp::SVF hatHp_, snareBp_, cymHp_;
  dsp::LoFi lofi_;
};

}  // namespace fk
