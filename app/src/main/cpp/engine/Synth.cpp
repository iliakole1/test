#include "Synth.h"

#include <algorithm>
#include <cstring>

#include "Instruments.h"
#include "Sfz.h"
#include "logue_params.gen.h"
#include "units/modfx/ensemble/dsp.h"
#include "Effects.h"

namespace fk {

namespace {
const ParamInfo kDelayParams[Delay::P_COUNT] = {
    {"TIME", "Time", 0, 1023, 420, "none"},
    {"SYNC", "Sync", 0, 5, 3, "strings"},
    {"FDBK", "Feedback", 0, 100, 35, "percent"},
    {"MIX", "Mix", 0, 100, 0, "percent"},
    {"TONE", "Tone", 0, 100, 60, "percent"},
    {"PING", "Ping-pong", 0, 1, 1, "onoff"},
};
const ParamInfo kReverbParams[Reverb::P_COUNT] = {
    {"TIME", "Size", 0, 1023, 520, "none"},
    {"MIX", "Mix", 0, 1023, 220, "none"},
    {"DAMP", "Damping", 0, 100, 45, "percent"},
    {"PDLY", "Pre-delay", 0, 200, 12, "msec"},
    {"WDTH", "Width", 0, 100, 80, "percent"},
};
}  // namespace

/* Chorus (nts1 ensemble) into a plain delay into a plain reverb. */
class MasterFx {
 public:
  static constexpr int kChorusCount = sizeof(gen::kEnsembleParams) / sizeof(ParamInfo);
  static constexpr int kDelayCount = Delay::P_COUNT;
  static constexpr int kReverbCount = Reverb::P_COUNT;
  static constexpr int kCount = kChorusCount + kDelayCount + kReverbCount;

  MasterFx() : chorusBuf_(EnsembleEngine::kBufferSize, 0.f) {
    chorus_.init(chorusBuf_.data());
    for (int i = 0; i < kCount; ++i) {
      const char *prefix = i < kChorusCount ? "Chorus " : i < kChorusCount + kDelayCount ? "Delay " : "Reverb ";
      const ParamInfo &src = i < kChorusCount ? gen::kEnsembleParams[i]
                             : i < kChorusCount + kDelayCount ? kDelayParams[i - kChorusCount]
                                                              : kReverbParams[i - kChorusCount - kDelayCount];
      labels_[i] = std::string(prefix) + src.label;
      info_[i] = src;
      info_[i].label = labels_[i].c_str();
    }
    info_[2].init = 0;  // chorus mix: off until a voice or the player wants it
    for (int i = 0; i < kCount; ++i) set(i, info_[i].init);
  }

  const ParamInfo &info(int i) const { return info_[i]; }
  int32_t value(int i) const { return values_[i].load(std::memory_order_relaxed); }

  void set(int i, int32_t v) {
    if (i < 0 || i >= kCount) return;
    v = std::clamp(v, info_[i].min, info_[i].max);
    values_[i].store(v, std::memory_order_relaxed);
    if (i < kChorusCount) chorus_.setParam(static_cast<uint8_t>(i), v);
    else if (i < kChorusCount + kDelayCount) delay_.setParam(i - kChorusCount, v);
    else reverb_.setParam(i - kChorusCount - kDelayCount, v);
  }

  void setTempo(float bpm) { delay_.setTempo(bpm); }

  /* In place on `stereo`; `scratch` is a same-sized buffer. */
  void process(float *stereo, float *scratch, uint32_t frames) {
    chorus_.process(stereo, scratch, frames);
    std::memcpy(stereo, scratch, sizeof(float) * 2 * frames);
    delay_.process(stereo, frames);
    reverb_.process(stereo, frames);
  }

 private:
  EnsembleEngine chorus_;
  Delay delay_;
  Reverb reverb_;
  std::vector<float> chorusBuf_;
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
      rhythm_(std::make_unique<Rhythm>()), seq_(std::make_unique<Sequencer>()) {
  for (int i = 0; i < instrumentCount(); ++i) {
    const std::string fam = instruments_[i]->family();
    if (fam == "Rompler") romplerIndex_ = i;
    if (fam == "Sampler") samplerIndex_ = i;
  }
  mono_.assign(kMaxBlock, 0.f);
  monoFade_.assign(kMaxBlock, 0.f);
  partBuf_.assign(kMaxBlock, 0.f);
  stereo_.assign(kMaxBlock * 2, 0.f);
}

Synth::~Synth() {
  // Audio must already be stopped: everything left is owned here and freed by
  // the members' destructors (parts, program references).
  collectGarbage();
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

void Synth::seqCommand(int command, int value) {
  Event e;
  e.type = Ev::kSeqCmd;
  e.a = static_cast<uint8_t>(command);
  e.value = value;
  post(e);
}

void Synth::seqAddNote(int start, int note, int length, int velocity) {
  Event e;
  e.type = Ev::kSeqAdd;
  e.value = start;
  e.a = static_cast<uint8_t>(note);
  e.b = static_cast<uint8_t>(velocity);
  e.instrument = static_cast<int16_t>(length);
  e.part = currentPartCtl_ >= 0 ? currentPartCtl_ : Sequencer::kLivePart;
  post(e);
}

int Synth::capturePart() {
  std::lock_guard<std::mutex> lock(ctlMutex_);
  const int src = selected_.load();
  // Pick a slot no note still uses; among those, the one captured longest ago.
  std::vector<SeqNote> scratch;
  SeqInfo info;
  seq_->snapshot(scratch, info);
  int slot = -1;
  for (int s = 0; s < Sequencer::kParts; ++s) {
    if (s == currentPartCtl_ || (info.usedParts & (1u << s))) continue;
    if (slot < 0 || partAge_[s] < partAge_[slot]) slot = s;
  }
  if (slot < 0) {  // all 24 in use: recycle the oldest that is not current
    for (int s = 0; s < Sequencer::kParts; ++s)
      if (s != currentPartCtl_ && (slot < 0 || partAge_[s] < partAge_[slot])) slot = s;
  }
  PartOwner next;
  next.inst = makeInstrument(src);
  if (!next.inst) return currentPartCtl_;
  if (src == romplerIndex_ || src == samplerIndex_) next.program = liveProgram_[src];
  Event e;
  e.type = Ev::kPartInstall;
  e.instrument = static_cast<int16_t>(slot);
  e.value = src;
  e.inst = next.inst.get();
  e.program = next.program.get();
  if (partOwner_[slot].inst) retiringParts_.push_back(std::move(partOwner_[slot]));
  partOwner_[slot] = std::move(next);
  partAge_[slot] = ++partClock_;
  currentPartCtl_ = slot;
  post(e);
  return slot;
}

void Synth::seqRemoveNote(int start, int note) {
  Event e;
  e.type = Ev::kSeqRemove;
  e.value = start;
  e.a = static_cast<uint8_t>(note);
  post(e);
}

bool Synth::postProgram(int instrument, std::unique_ptr<SamplerProgram> p) {
  if (instrument < 0 || !p) return false;
  std::shared_ptr<const SamplerProgram> shared(std::move(p));
  {
    std::lock_guard<std::mutex> lock(ctlMutex_);
    programRefs_[shared.get()] = shared;
    liveProgram_[instrument] = shared;
  }
  Event e;
  e.type = Ev::kSwap;
  e.instrument = static_cast<int16_t>(instrument);
  e.program = shared.get();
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
  if (!decodeAudio(bytes, *s, error)) return false;
  s->name = wavPath.substr(wavPath.find_last_of("/:") + 1);
  return postProgram(samplerIndex_, makeSingleSampleProgram(std::move(s), rootKey));
}

void Synth::collectGarbage() {
  std::lock_guard<std::mutex> lock(ctlMutex_);
  // A program the live instrument let go of survives as long as a part uses it.
  const SamplerProgram *p;
  while (retired_.pop(p)) programRefs_.erase(p);
  Instrument *old;
  while (retiredParts_.pop(old)) {
    retiringParts_.erase(std::remove_if(retiringParts_.begin(), retiringParts_.end(),
                                        [old](const PartOwner &o) { return o.inst.get() == old; }),
                         retiringParts_.end());
  }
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
        seq_->liveNoteOn(e.a, e.b);
        rhythm_->notePlayed();
      }
      break;
    case Ev::kNoteOff:
      if (rhythm_->owns(e.a)) {
        rhythm_->zoneNoteOff(e.a);
        break;
      }
      cur.noteOff(e.a);
      seq_->liveNoteOff(e.a);
      if (fading_ >= 0) instruments_[fading_]->noteOff(e.a);
      break;
    case Ev::kAllOff:
      cur.allNotesOff();
      if (fading_ >= 0) instruments_[fading_]->allNotesOff();
      break;
    case Ev::kSelect:
      if (e.instrument == active_) break;
      seq_->stopAll(cur, parts_.data());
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
    case Ev::kSeqCmd:
      seq_->setTransportRunning(running_);
      seq_->command(e.a, e.value);
      if (!seq_->wantsTransport()) seq_->stopAll(cur, parts_.data());
      break;
    case Ev::kSeqAdd: seq_->addNote(e.value, e.a, e.instrument, e.b, e.part); break;
    case Ev::kPartInstall: {
      // Copy the live voice into the fresh instance: setParam allocates nothing.
      Instrument &src = *instruments_[e.value];
      if (e.value == romplerIndex_ || e.value == samplerIndex_)
        static_cast<SamplerInstrument *>(e.inst)->swapProgram(e.program);
      for (int p = 0; p < src.paramCount(); ++p) e.inst->setParam(p, src.paramValue(p));
      Instrument *old = parts_[e.instrument];
      parts_[e.instrument] = e.inst;
      if (old) {
        old->allNotesOff();
        retiredParts_.push(old);
      }
      seq_->setRecordPart(e.instrument);
      break;
    }
    case Ev::kSeqRemove: seq_->removeNote(e.value, e.a); break;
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

/* One transport tick: bar lines start whatever is waiting, the rhythm steps
 * on its grid, the sequencer plays, and a click counts in recordings that
 * have no drums under them. */
void Synth::onTick() {
  const int bpb = rhythm_->beatsPerBar();
  const int barTicks = bpb * Sequencer::kPpq;
  const bool barLine = tick_ % barTicks == 0;
  if (barLine && rhythm_->startPending()) rhythm_->begin();
  if (rhythm_->playing()) {
    const int tps = Sequencer::kPpq / std::max(1, rhythm_->stepsPerBeat());
    if (tick_ % tps == 0) rhythm_->tick(static_cast<int>((tick_ % barTicks) / tps));
  }
  seq_->tick(tick_, barLine, bpb, *instruments_[active_], parts_.data());
  if ((seq_->countingIn() || seq_->recording()) && !rhythm_->playing() && tick_ % Sequencer::kPpq == 0) {
    rhythm_->click(barLine);
  }
  ++tick_;
}

void Synth::renderSegment(float *out, uint32_t n) {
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
  // Parts: the sequencer's voice snapshots, only while they sound.
  for (Instrument *part : parts_) {
    if (!part || part->activeVoices() == 0) continue;
    part->process(partBuf_.data(), n);
    for (uint32_t i = 0; i < n; ++i) mono_[i] += partBuf_[i];
  }
  rhythm_->process(mono_.data(), n);
  for (uint32_t i = 0; i < n; ++i) {
    const float s = mono_[i] * gain_;
    stereo_[2 * i] = s;
    stereo_[2 * i + 1] = s;
  }
  fx_->setTempo(rhythm_->tempo());
  fx_->process(stereo_.data(), out, n);
  std::memcpy(out, stereo_.data(), sizeof(float) * 2 * n);
}

void Synth::render(float *out, uint32_t frames) {
  Event e;
  while (events_.pop(e)) handle(e);

  const bool wanted = rhythm_->playing() || rhythm_->startPending() || seq_->wantsTransport();
  if (!running_ && wanted) {
    running_ = true;
    tick_ = 0;
    toNextTick_ = 0.0;
    seq_->transportStarted(0);
  }

  uint32_t done = 0;
  while (done < frames) {
    if (running_ && toNextTick_ < 1.0) {
      onTick();
      toNextTick_ += dsp::kSampleRate * 60.0 / (rhythm_->tempo() * Sequencer::kPpq);
      if (!rhythm_->playing() && !rhythm_->startPending() && !seq_->wantsTransport()) running_ = false;
    }
    uint32_t n = std::min(kMaxBlock, frames - done);
    if (running_) n = std::min<uint32_t>(n, static_cast<uint32_t>(std::max(1.0, toNextTick_)));
    renderSegment(out + 2 * done, n);
    if (running_) toNextTick_ -= n;
    done += n;
  }
  seq_->publish();
  activeVoices_.store(instruments_[active_]->activeVoices(), std::memory_order_relaxed);
}

}  // namespace fk
