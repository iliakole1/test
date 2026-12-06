#pragma once

/*
 * The master delay and reverb. Plain on purpose: a clean digital echo that
 * can lock to the rhythm's tempo, and a Freeverb-style room. Both stereo
 * interleaved, in place, allocation only at construction.
 */

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <vector>

#include "dsp_util.h"

namespace fk {

class Delay {
 public:
  enum ParamId { P_TIME = 0, P_SYNC, P_FEEDBACK, P_MIX, P_TONE, P_PINGPONG, P_COUNT };
  /* Note values for P_SYNC, in beats. 0 = free time. */
  static constexpr float kSyncBeats[] = {0.f, 1.f, 0.75f, 0.5f, 1.f / 3.f, 0.25f};
  static constexpr uint32_t kMax = 48000 * 2;  // 2 s

  Delay() : l_(kMax, 0.f), r_(kMax, 0.f) {}

  void setParam(int id, int32_t v) {
    switch (id) {
      case P_TIME: { const float k = v / 1023.f; timeMs_ = 20.f + k * k * 1180.f; break; }
      case P_SYNC: sync_ = std::clamp(v, 0, 5); break;
      case P_FEEDBACK: feedback_ = v * 0.0092f; break;  // tops out at 0.92: long, never runaway
      case P_MIX: mix_ = v * 0.01f; break;
      case P_TONE: tone_ = 0.15f + 0.84f * v * 0.01f; break;
      case P_PINGPONG: ping_ = v != 0; break;
      default: break;
    }
  }
  void setTempo(float bpm) { bpm_ = bpm > 1.f ? bpm : 120.f; }

  void process(float *io, uint32_t frames) {
    if (mix_ <= 0.f && idle_) return;
    const float ms = sync_ ? kSyncBeats[sync_] * 60000.f / bpm_ : timeMs_;
    const float target = std::clamp(ms * 48.f, 32.f, static_cast<float>(kMax - 4));
    float peak = 0.f;
    for (uint32_t n = 0; n < frames; ++n) {
      delay_ += (target - delay_) * 0.0005f;  // glide, so time changes pitch-bend instead of click
      float rp = static_cast<float>(w_) - delay_;
      if (rp < 0.f) rp += kMax;
      const uint32_t i0 = static_cast<uint32_t>(rp) % kMax;
      const uint32_t i1 = (i0 + 1) % kMax;
      const float f = rp - std::floor(rp);
      const float dl = l_[i0] + (l_[i1] - l_[i0]) * f;
      const float dr = r_[i0] + (r_[i1] - r_[i0]) * f;
      const float inL = io[2 * n], inR = io[2 * n + 1];
      // One-pole low-pass in the loop: each repeat a little darker.
      lpL_ += (dl - lpL_) * tone_;
      lpR_ += (dr - lpR_) * tone_;
      if (ping_) {
        l_[w_] = (inL + inR) * 0.5f + lpR_ * feedback_;
        r_[w_] = lpL_ * feedback_;
      } else {
        l_[w_] = inL + lpL_ * feedback_;
        r_[w_] = inR + lpR_ * feedback_;
      }
      w_ = (w_ + 1) % kMax;
      io[2 * n] = inL + dl * mix_;
      io[2 * n + 1] = inR + dr * mix_;
      peak = std::max(peak, std::fabs(dl) + std::fabs(dr));
    }
    idle_ = peak < 1e-5f;
  }

 private:
  std::vector<float> l_, r_;
  uint32_t w_ = 0;
  float delay_ = 9600.f, timeMs_ = 375.f, feedback_ = 0.35f, mix_ = 0.f, tone_ = 0.6f, bpm_ = 112.f;
  float lpL_ = 0.f, lpR_ = 0.f;
  int sync_ = 3;
  bool ping_ = true, idle_ = true;
};

/* Schroeder–Moorer reverb in the Freeverb arrangement: 8 damped combs into
 * 4 all-passes per side, right side detuned for width. */
class Reverb {
 public:
  enum ParamId { P_TIME = 0, P_MIX, P_DAMP, P_PREDELAY, P_WIDTH, P_COUNT };

  Reverb() : pre_(48000 / 5, 0.f) {
    static const int kComb[8] = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
    static const int kAll[4] = {556, 441, 341, 225};
    const float s = 48000.f / 44100.f;
    for (int i = 0; i < 8; ++i) {
      combL_[i].buf.assign(static_cast<size_t>(kComb[i] * s), 0.f);
      combR_[i].buf.assign(static_cast<size_t>((kComb[i] + 23) * s), 0.f);
    }
    for (int i = 0; i < 4; ++i) {
      allL_[i].buf.assign(static_cast<size_t>(kAll[i] * s), 0.f);
      allR_[i].buf.assign(static_cast<size_t>((kAll[i] + 23) * s), 0.f);
    }
  }

  void setParam(int id, int32_t v) {
    switch (id) {
      case P_TIME: room_ = 0.70f + 0.28f * (v / 1023.f); break;
      case P_MIX: mix_ = v / 1023.f; break;
      case P_DAMP: damp_ = v * 0.01f * 0.5f; break;
      case P_PREDELAY: preLen_ = std::clamp<uint32_t>(static_cast<uint32_t>(v * 48), 1, static_cast<uint32_t>(pre_.size()) - 1); break;
      case P_WIDTH: width_ = v * 0.01f; break;
      default: break;
    }
  }

  void process(float *io, uint32_t frames) {
    if (mix_ <= 0.f) return;
    const float wet1 = mix_ * 1.8f * (width_ * 0.5f + 0.5f);
    const float wet2 = mix_ * 1.8f * ((1.f - width_) * 0.5f);
    for (uint32_t n = 0; n < frames; ++n) {
      const float inL = io[2 * n], inR = io[2 * n + 1];
      pre_[preW_] = (inL + inR) * 0.015f;
      const size_t rp = (preW_ + pre_.size() - preLen_) % pre_.size();
      const float x = pre_[rp];
      preW_ = (preW_ + 1) % pre_.size();
      float l = 0.f, r = 0.f;
      for (int i = 0; i < 8; ++i) {
        l += combL_[i].run(x, room_, damp_);
        r += combR_[i].run(x, room_, damp_);
      }
      for (int i = 0; i < 4; ++i) {
        l = allL_[i].run(l);
        r = allR_[i].run(r);
      }
      io[2 * n] = inL + l * wet1 + r * wet2;
      io[2 * n + 1] = inR + r * wet1 + l * wet2;
    }
  }

 private:
  struct Comb {
    std::vector<float> buf;
    size_t i = 0;
    float store = 0.f;
    float run(float x, float fb, float damp) {
      const float y = buf[i];
      store = y * (1.f - damp) + store * damp;
      buf[i] = x + store * fb;
      if (++i >= buf.size()) i = 0;
      return y;
    }
  };
  struct AllPass {
    std::vector<float> buf;
    size_t i = 0;
    float run(float x) {
      const float b = buf[i];
      buf[i] = x + b * 0.5f;
      if (++i >= buf.size()) i = 0;
      return b - x;
    }
  };
  std::array<Comb, 8> combL_, combR_;
  std::array<AllPass, 4> allL_, allR_;
  std::vector<float> pre_;
  size_t preW_ = 0;
  uint32_t preLen_ = 576;
  float room_ = 0.84f, mix_ = 0.2f, damp_ = 0.22f, width_ = 0.8f;
};

}  // namespace fk
