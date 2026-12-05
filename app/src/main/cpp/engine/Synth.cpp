#include "Synth.h"

#include <algorithm>
#include <cstring>

#include "Instruments.h"
#include "Sfz.h"
#include "logue_params.gen.h"
#include "units/modfx/ensemble/dsp.h"
#include "units/revfx/shimmer/dsp.h"

namespace fk {

/* Chorus into shimmer reverb, both straight from nts1-mkii-lab. */
class MasterFx {
 public:
  static constexpr int kChorusCount = sizeof(gen::kEnsembleParams) / sizeof(ParamInfo);
  static constexpr int kReverbCount = sizeof(gen::kShimmerParams) / sizeof(ParamInfo);
  static constexpr int kCount = kChorusCount + kReverbCount;

  MasterFx() : chorusBuf_(EnsembleEngine::kBufferSize, 0.f), reverbBuf_(ShimmerEngine::kBufferSize, 0.f) {
    chorus_.init(chorusBuf_.data());
    reverb_.init(reverbBuf_.data());
    for (int i = 0; i < kCount; ++i) {
      const ParamInfo &src = i < kChorusCount ? gen::kEnsembleParams[i] : gen::kShimmerParams[i - kChorusCount];
      labels_[i] = std::string(i < kChorusCount ? "Chorus " : "Reverb ") + src.label;
      info_[i] = src;
      info_[i].label = labels_[i].c_str();
    }
    // Gentler than the hardware defaults: a keyboard app is played dry-ish.
    info_[2].init = 25;                 // chorus mix %
    info_[kChorusCount + 2].init = 180; // reverb mix
    for (int i = 0; i < kCount; ++i) set(i, info_[i].init);
  }

  const ParamInfo &info(int i) const { return info_[i]; }
  int32_t value(int i) const { return values_[i].load(std::memory_order_relaxed); }

  void set(int i, int32_t v) {
    if (i < 0 || i >= kCount) return;
    v = std::clamp(v, info_[i].min, info_[i].max);
    values_[i].store(v, std::memory_order_relaxed);
    if (i < kChorusCount) chorus_.setParam(static_cast<uint8_t>(i), v);
    else reverb_.setParam(static_cast<uint8_t>(i - kChorusCount), v);
  }

  void process(float *stereo, float *scratch, uint32_t frames) {
    chorus_.process(stereo, scratch, frames);
    reverb_.process(scratch, stereo, frames);
  }

 private:
  EnsembleEngine chorus_;
  ShimmerEngine reverb_;
  std::vector<float> chorusBuf_, reverbBuf_;
  ParamInfo info_[kCount]{};
  std::string labels_[kCount];
  std::atomic<int32_t> values_[kCount]{};
};

namespace {
constexpr uint32_t kMaxBlock = 256;
constexpr uint32_t kFadeMax = 48000 * 3;  // let a switched-away instrument ring for <= 3 s
}  // namespace

Synth::Synth(std::unique_ptr<FileSource> files)
    : files_(std::move(files)), instruments_(makeInstruments()), fx_(std::make_unique<MasterFx>()),
      rhythm_(std::make_unique<Rhythm>()) {
  for (int i = 0; i < instrumentCount(); ++i) {
    const std::string fam = instruments_[i]->family();
    if (fam == "Rompler") romplerIndex_ = i;
    if (fam == "Sampler") samplerIndex_ = i;
  }
  mono_.assign(kMaxBlock, 0.f);
  monoFade_.assign(kMaxBlock, 0.f);
  stereo_.assign(kMaxBlock * 2, 0.f);
}

Synth::~Synth() {
  // Audio must already be stopped. Free whatever programs are still loaded.
  collectGarbage();
  for (int idx : {romplerIndex_, samplerIndex_}) {
    if (idx < 0) continue;
    auto *s = static_cast<SamplerInstrument *>(instruments_[idx].get());
    delete s->swapProgram(nullptr);
  }
}

int Synth::fxParamCount() const { return MasterFx::kCount; }
const ParamInfo &Synth::fxParam(int i) const { return fx_->info(i); }
int32_t Synth::fxParamValue(int i) const { return fx_->value(i); }

void Synth::post(const Event &e) {
  std::lock_guard<std::mutex> lock(postMutex_);
  events_.push(e);  // a full queue drops the event; 1024 is far beyond ten fingers
}

void Synth::selectInstrument(int index) {
  if (index < 0 || index >= instrumentCount()) return;
  selected_ = index;
  Event e;
  e.type = Ev::kSelect;
  e.instrument = static_cast<int16_t>(index);
  post(e);
}

void Synth::noteOn(uint8_t note, uint8_t velocity) {
  Event e;
  e.type = Ev::kNoteOn;
  e.a = note;
  e.b = velocity;
  post(e);
}

void Synth::noteOff(uint8_t note) {
  Event e;
  e.type = Ev::kNoteOff;
  e.a = note;
  post(e);
}

void Synth::allNotesOff() {
  Event e;
  e.type = Ev::kAllOff;
  post(e);
}

void Synth::setParam(int instrument, int param, int32_t value) {
  Event e;
  e.type = Ev::kParam;
  e.instrument = static_cast<int16_t>(instrument);
  e.a = static_cast<uint8_t>(param);
  e.value = value;
  post(e);
}

void Synth::setFxParam(int param, int32_t value) {
  Event e;
  e.type = Ev::kFxParam;
  e.a = static_cast<uint8_t>(param);
  e.value = value;
  post(e);
}

void Synth::setExpression(float x) {
  Event e;
  e.type = Ev::kExpr;
  e.f = x;
  post(e);
}

void Synth::setBend(float semitones) {
  Event e;
  e.type = Ev::kBend;
  e.f = semitones;
  post(e);
}

void Synth::setMasterGain(float gain) {
  Event e;
  e.type = Ev::kGain;
  e.f = gain;
  post(e);
}

void Synth::setRhythmParam(int param, int32_t value) {
  Event e;
  e.type = Ev::kRhythmParam;
  e.a = static_cast<uint8_t>(param);
  e.value = value;
  post(e);
}

void Synth::rhythmCommand(int command) {
  Event e;
  e.type = Ev::kRhythmCmd;
  e.a = static_cast<uint8_t>(command);
  post(e);
}

bool Synth::postProgram(int instrument, std::unique_ptr<SamplerProgram> p) {
  if (instrument < 0 || !p) return false;
  Event e;
  e.type = Ev::kSwap;
  e.instrument = static_cast<int16_t>(instrument);
  e.program = p.release();
  post(e);
  return true;
}

bool Synth::loadRomplerProgram(const std::string &sfzPath, std::string *error) {
  auto p = loadSfz(*files_, sfzPath, error);
  return postProgram(romplerIndex_, std::move(p));
}

bool Synth::loadUserSample(const std::string &wavPath, uint8_t rootKey, std::string *error) {
  std::vector<uint8_t> bytes;
  if (!files_->read(wavPath, bytes)) {
    if (error) *error = "cannot read " + wavPath;
    return false;
  }
  auto s = std::make_shared<SampleBuffer>();
  if (!decodeWav(bytes, *s, error)) return false;
  s->name = wavPath.substr(wavPath.find_last_of("/:") + 1);
  return postProgram(samplerIndex_, makeSingleSampleProgram(std::move(s), rootKey));
}

void Synth::collectGarbage() {
  const SamplerProgram *p;
  while (retired_.pop(p)) delete p;
}

// ---- audio thread ----------------------------------------------------------

void Synth::handle(const Event &e) {
  Instrument &cur = *instruments_[active_];
  switch (e.type) {
    case Ev::kNoteOn:
      // Below the split, with accompaniment on, keys pick the chord instead.
      if (rhythm_->claims(e.a)) {
        rhythm_->zoneNoteOn(e.a);
      } else {
        cur.noteOn(e.a, e.b);
        rhythm_->notePlayed();
      }
      break;
    case Ev::kNoteOff:
      if (rhythm_->owns(e.a)) {
        rhythm_->zoneNoteOff(e.a);
        break;
      }
      cur.noteOff(e.a);
      if (fading_ >= 0) instruments_[fading_]->noteOff(e.a);
      break;
    case Ev::kAllOff:
      cur.allNotesOff();
      if (fading_ >= 0) instruments_[fading_]->allNotesOff();
      break;
    case Ev::kSelect:
      if (e.instrument == active_) break;
      cur.allNotesOff();
      fading_ = active_;  // keeps rendering until its tails are done
      fadeFrames_ = 0;
      active_ = e.instrument;
      instruments_[active_]->setExpression(expression_);
      instruments_[active_]->setBend(bend_);
      break;
    case Ev::kParam:
      if (e.instrument >= 0 && e.instrument < instrumentCount())
        instruments_[e.instrument]->setParam(e.a, e.value);
      break;
    case Ev::kFxParam: fx_->set(e.a, e.value); break;
    case Ev::kExpr:
      expression_ = e.f;
      cur.setExpression(e.f);
      break;
    case Ev::kBend:
      bend_ = e.f;
      cur.setBend(e.f);
      break;
    case Ev::kGain: gain_ = e.f; break;
    case Ev::kRhythmParam: rhythm_->setParam(e.a, e.value); break;
    case Ev::kRhythmCmd: rhythm_->command(e.a); break;
    case Ev::kSwap: {
      auto *s = static_cast<SamplerInstrument *>(instruments_[e.instrument].get());
      const SamplerProgram *old = s->swapProgram(e.program);
      if (old && !retired_.push(old)) {
        // Never free on the audio thread. If the control side has stopped
        // collecting, leaking one program is the lesser evil.
      }
      break;
    }
  }
}

void Synth::render(float *out, uint32_t frames) {
  Event e;
  while (events_.pop(e)) handle(e);

  uint32_t done = 0;
  while (done < frames) {
    const uint32_t n = std::min(kMaxBlock, frames - done);
    instruments_[active_]->process(mono_.data(), n);
    if (fading_ >= 0) {
      Instrument &f = *instruments_[fading_];
      f.process(monoFade_.data(), n);
      for (uint32_t i = 0; i < n; ++i) mono_[i] += monoFade_[i];
      fadeFrames_ += n;
      if (f.activeVoices() == 0 || fadeFrames_ > kFadeMax) {
        f.allNotesOff();
        fading_ = -1;
      }
    }
    rhythm_->process(mono_.data(), n);
    for (uint32_t i = 0; i < n; ++i) {
      const float s = mono_[i] * gain_;
      stereo_[2 * i] = s;
      stereo_[2 * i + 1] = s;
    }
    float *dst = out + 2 * done;
    fx_->process(stereo_.data(), dst, n);
    // MasterFx leaves the result in its first buffer; copy it out.
    std::memcpy(dst, stereo_.data(), sizeof(float) * 2 * n);
    done += n;
  }
  activeVoices_.store(instruments_[active_]->activeVoices(), std::memory_order_relaxed);
}

}  // namespace fk
