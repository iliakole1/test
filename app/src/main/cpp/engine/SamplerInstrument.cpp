#include "SamplerInstrument.h"

#include <algorithm>
#include <cmath>

namespace fk {
namespace {

const ParamInfo kParams[SamplerInstrument::P_COUNT] = {
    {"ATK", "Attack", 0, 4000, 2, "msec"},
    {"DEC", "Decay", 1, 8000, 1000, "msec"},
    {"SUS", "Sustain", 0, 100, 100, "percent"},
    {"REL", "Release", 1, 8000, 300, "msec"},
    {"CUTF", "Cutoff", 0, 1023, 1023, "none"},
    {"RESO", "Resonance", 0, 100, 0, "percent"},
    {"VCUT", "Vel > Cutoff", 0, 100, 30, "percent"},
    {"VSEN", "Velocity", 0, 100, 70, "percent"},
    {"TUNE", "Tune", -24, 24, 0, "semi"},
    {"VOIC", "Voices", 1, 16, 12, "none"},
    {"STRT", "Start", 0, 999, 0, "permille"},
    {"LOOP", "Loop", 0, 1, 0, "onoff"},
    {"LPST", "Loop start", 0, 1000, 0, "permille"},
    {"LPEN", "Loop end", 0, 1000, 1000, "permille"},
    {"ROOT", "Root key", 24, 96, 60, "note"},
};

constexpr uint32_t kBlock = 32;  // filter coefficients update rate

inline float hermite(float xm1, float x0, float x1, float x2, float t) {
  const float c = (x1 - xm1) * 0.5f;
  const float v = x0 - x1;
  const float w = c + v;
  const float a = w + v + (x2 - x0) * 0.5f;
  const float b = w + a;
  return (((a * t) - b) * t + c) * t + x0;
}

}  // namespace

SamplerInstrument::SamplerInstrument(Mode mode) : mode_(mode) {
  initValues(P_COUNT);
  for (auto &v : voices_) {
    v.env.init();
    v.filter.reset();
  }
  for (int i = 0; i < P_COUNT; ++i) apply(i, kParams[i].init);
}

const ParamInfo &SamplerInstrument::param(int index) const { return kParams[index]; }

const char *SamplerInstrument::programName() const {
  const SamplerProgram *p = program_;
  return p ? p->name.c_str() : "";
}

void SamplerInstrument::setParam(int index, int32_t value) {
  if (index < 0 || index >= paramCount()) return;
  apply(index, value);
}

void SamplerInstrument::apply(int index, int32_t value) {
  value = std::clamp(value, kParams[index].min, kParams[index].max);
  storeValue(index, value);
  switch (index) {
    case P_ATTACK: attackMs_ = static_cast<float>(value); break;
    case P_DECAY: decayMs_ = static_cast<float>(value); break;
    case P_SUSTAIN: sustain_ = value * 0.01f; break;
    case P_RELEASE: releaseMs_ = static_cast<float>(value); break;
    case P_CUTOFF: cutoff_ = value / 1023.f; break;
    case P_RESO: reso_ = value * 0.01f; break;
    case P_VEL_CUTOFF: velCutoff_ = value * 0.01f; break;
    case P_VELO: velSens_ = value * 0.01f; break;
    case P_TUNE: tune_ = static_cast<float>(value); break;
    case P_VOICES:
      for (int i = value; i < voiceCount_; ++i) voices_[i].env.kill();
      voiceCount_ = value;
      break;
    case P_START: start_ = value * 0.001f; break;
    case P_LOOP: loopOn_ = value != 0; break;
    case P_LOOP_START: loopStart_ = value * 0.001f; break;
    case P_LOOP_END: loopEnd_ = value * 0.001f; break;
    case P_ROOT: root_ = value; break;
    default: break;
  }
  // Envelope changes reach sounding voices too, so the knobs feel live.
  if (index <= P_RELEASE) {
    for (auto &v : voices_) {
      v.env.setAttack(attackMs_);
      v.env.setDecay(decayMs_);
      v.env.setSustain(sustain_);
      v.env.setRelease(releaseMs_);
    }
  }
}

const SamplerProgram *SamplerInstrument::swapProgram(const SamplerProgram *next) {
  for (auto &v : voices_) {
    v.env.kill();
    v.zone = nullptr;
    v.held = false;
  }
  const SamplerProgram *old = program_;
  program_ = next;
  if (next && mode_ == Mode::kRompler) {
    apply(P_ATTACK, static_cast<int32_t>(next->env.attackMs));
    apply(P_DECAY, static_cast<int32_t>(next->env.decayMs));
    apply(P_SUSTAIN, static_cast<int32_t>(next->env.sustain * 100.f));
    apply(P_RELEASE, static_cast<int32_t>(next->env.releaseMs));
  }
  if (next && mode_ == Mode::kSampler && !next->zones.empty()) {
    const Zone &z = next->zones.front();
    const float n = static_cast<float>(std::max<uint32_t>(1, z.sample->frames()));
    apply(P_LOOP, z.loopMode == LoopMode::kNoLoop ? 0 : 1);
    apply(P_LOOP_START, static_cast<int32_t>(z.loopStart / n * 1000.f));
    apply(P_LOOP_END, z.loopMode == LoopMode::kNoLoop ? 1000 : static_cast<int32_t>(z.loopEnd / n * 1000.f));
    apply(P_START, 0);
    apply(P_ROOT, z.rootKey);
  }
  return old;
}

SamplerInstrument::Voice *SamplerInstrument::allocate() {
  for (int i = 0; i < voiceCount_; ++i)
    if (voices_[i].env.isIdle()) return &voices_[i];
  Voice *best = nullptr;
  float quietest = 2.f;
  for (int i = 0; i < voiceCount_; ++i) {
    Voice &v = voices_[i];
    if (!v.held && v.env.value() < quietest) {
      quietest = v.env.value();
      best = &v;
    }
  }
  if (best) return best;
  best = &voices_[0];
  for (int i = 1; i < voiceCount_; ++i)
    if (voices_[i].age < best->age) best = &voices_[i];
  return best;
}

void SamplerInstrument::startVoice(Voice &v, const Zone &z, uint8_t note, uint8_t velocity) {
  const uint32_t frames = z.sample->frames();
  v.zone = &z;
  v.note = note;
  v.held = true;
  v.age = ++ageCounter_;
  v.velocity = velocity / 127.f;
  const float velAmp = 1.f - velSens_ + velSens_ * v.velocity * v.velocity;
  v.gain = z.gain * velAmp;

  if (mode_ == Mode::kSampler) {
    v.start = static_cast<uint32_t>(start_ * frames);
    v.end = frames;
    v.loopMode = loopOn_ ? LoopMode::kLoopSustain : LoopMode::kNoLoop;
    v.loopStart = static_cast<uint32_t>(std::min(loopStart_, loopEnd_) * (frames - 1));
    v.loopEnd = static_cast<uint32_t>(std::max(loopStart_, loopEnd_) * (frames - 1));
    if (v.loopEnd < v.loopStart + 32) v.loopMode = LoopMode::kNoLoop;
  } else {
    v.start = z.offset;
    v.end = z.end ? z.end : frames;
    v.loopMode = z.loopMode;
    v.loopStart = z.loopStart;
    v.loopEnd = z.loopEnd;
  }
  v.pos = v.start;
  v.env.setAttack(attackMs_);
  v.env.setDecay(decayMs_);
  v.env.setSustain(sustain_);
  v.env.setRelease(releaseMs_);
  v.env.gateOn(true);
  v.filter.reset();
}

void SamplerInstrument::noteOn(uint8_t note, uint8_t velocity) {
  const SamplerProgram *p = program_;
  if (!p) return;
  const uint32_t rr = rrCounter_++;
  for (const Zone &z : p->zones) {
    if (note < z.loKey || note > z.hiKey || velocity < z.loVel || velocity > z.hiVel) continue;
    if (z.seqLength > 1 && (rr % z.seqLength) + 1 != z.seqPosition) continue;
    Voice *v = allocate();
    startVoice(*v, z, note, velocity);
  }
}

void SamplerInstrument::noteOff(uint8_t note) {
  for (auto &v : voices_) {
    if (!v.held || v.note != note) continue;
    v.held = false;
    if (v.loopMode != LoopMode::kOneShot) v.env.gateOff();
  }
}

void SamplerInstrument::allNotesOff() {
  for (auto &v : voices_) {
    v.held = false;
    v.env.gateOff();
  }
}

int SamplerInstrument::activeVoices() const {
  int n = 0;
  for (int i = 0; i < voiceCount_; ++i)
    if (!voices_[i].env.isIdle()) ++n;
  return n;
}

float SamplerInstrument::cutoffHz(const Voice &v) const {
  const float k = cutoff_ + velCutoff_ * (v.velocity - 0.6f) * 0.6f + expression_ * 0.3f;
  return 20.f * std::pow(1000.f, std::clamp(k, 0.f, 1.f));
}

void SamplerInstrument::process(float *out, uint32_t frames) {
  std::fill(out, out + frames, 0.f);
  if (!program_) return;

  for (int vi = 0; vi < voiceCount_; ++vi) {
    Voice &v = voices_[vi];
    if (v.env.isIdle() || !v.zone) continue;
    const SampleBuffer &s = *v.zone->sample;
    const float *d = s.data.data();
    const int64_t last = static_cast<int64_t>(s.frames()) - 1;
    const uint8_t root = mode_ == Mode::kSampler ? static_cast<uint8_t>(root_) : v.zone->rootKey;
    const float semis = (v.note - root) + (v.zone->tuneCents * 0.01f) + tune_ + bend_;
    const double inc = std::pow(2.0, semis / 12.0) * (s.sampleRate / dsp::kSampleRate);

    for (uint32_t n0 = 0; n0 < frames; n0 += kBlock) {
      const uint32_t n1 = std::min(frames, n0 + kBlock);
      const float hz = cutoffHz(v);
      const bool filtered = hz < 18000.f || reso_ > 0.01f;
      if (filtered) v.filter.setCutoff(hz, reso_ * 0.9f);

      for (uint32_t n = n0; n < n1; ++n) {
        const bool looping = v.loopMode == LoopMode::kLoopContinuous ||
                             (v.loopMode == LoopMode::kLoopSustain && v.held);
        if (looping && v.pos > v.loopEnd) v.pos -= (v.loopEnd - v.loopStart + 1);
        if (v.pos >= v.end - 1 || v.pos >= last) {
          v.env.kill();
          break;
        }
        const int64_t i = static_cast<int64_t>(v.pos);
        const float t = static_cast<float>(v.pos - i);
        auto at = [&](int64_t k) {
          if (looping && k > v.loopEnd) k -= (v.loopEnd - v.loopStart + 1);
          return d[std::clamp<int64_t>(k, 0, last)];
        };
        float x = hermite(at(i - 1), d[i], at(i + 1), at(i + 2), t);
        if (filtered) x = v.filter.lowpass(x);
        out[n] += x * v.gain * v.env.next();
        v.pos += inc;
      }
      if (v.env.isIdle()) break;
    }
  }
  for (uint32_t n = 0; n < frames; ++n) out[n] = dsp::softclipf(out[n] * 0.7f);
}

}  // namespace fk
