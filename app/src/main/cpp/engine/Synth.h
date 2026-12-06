#pragma once

/*
 * The platform-independent heart of the app: owns every instrument and the
 * master effects, takes events from any control thread, renders stereo on the
 * audio thread. No Android headers here, so host/ builds and tests it.
 *
 *   control threads ──(mutex)──▶ event queue ──▶ audio thread (lock-free)
 *   audio thread ──▶ retired programs ──▶ control thread frees them
 */

#include <memory>
#include <array>
#include <mutex>
#include <unordered_map>
#include <string>
#include <vector>

#include "FileSource.h"
#include "Instrument.h"
#include "Rhythm.h"
#include "Sequencer.h"
#include "SamplerInstrument.h"
#include "SpscQueue.h"

namespace fk {

class MasterFx;

class Synth {
 public:
  explicit Synth(std::unique_ptr<FileSource> files);
  ~Synth();

  // ---- catalogue (any thread) ---------------------------------------------
  int instrumentCount() const { return static_cast<int>(instruments_.size()); }
  const Instrument &instrument(int i) const { return *instruments_[i]; }
  int romplerIndex() const { return romplerIndex_; }
  int samplerIndex() const { return samplerIndex_; }

  int fxParamCount() const;
  const ParamInfo &fxParam(int i) const;
  int32_t fxParamValue(int i) const;

  /* The rhythm section. Read its description and state from any thread;
   * change it only through setRhythmParam / rhythmCommand. */
  const Rhythm &rhythm() const { return *rhythm_; }

  // ---- control (UI, MIDI threads) -----------------------------------------
  void selectInstrument(int index);
  int selectedInstrument() const { return selected_; }
  void noteOn(uint8_t note, uint8_t velocity);
  void noteOff(uint8_t note);
  void allNotesOff();
  void setParam(int instrument, int param, int32_t value);
  void setFxParam(int param, int32_t value);
  void setExpression(float x);
  void setBend(float semitones);
  void setMasterGain(float gain);
  void setRhythmParam(int param, int32_t value);
  void rhythmCommand(int command);

  // ---- sequencer ----------------------------------------------------------
  void seqCommand(int command, int value);
  void seqAddNote(int start, int note, int length, int velocity);
  void seqRemoveNote(int start, int note);

  /* Snapshot the selected voice (instrument + every parameter + sample
   * program) into a part; notes recorded from now on play with it, so they
   * keep their sound when you change voice. Call when recording starts and
   * whenever the voice changes. Returns the part slot. Control thread. */
  int capturePart();
  int seqSnapshot(std::vector<SeqNote> &notes, SeqInfo &info) { return seq_->snapshot(notes, info); }

  /* Blocking file work: call from a background thread. */
  bool loadRomplerProgram(const std::string &sfzPath, std::string *error = nullptr);
  bool loadUserSample(const std::string &wavPath, uint8_t rootKey, std::string *error = nullptr);

  /* Frees programs the audio thread has let go of. Cheap; call often. */
  void collectGarbage();

  // ---- audio thread -------------------------------------------------------
  void render(float *interleavedStereo, uint32_t frames);
  int activeVoices() const { return activeVoices_.load(std::memory_order_relaxed); }

 private:
  enum class Ev : uint8_t { kNoteOn, kNoteOff, kAllOff, kSelect, kParam, kFxParam, kExpr, kBend, kGain, kSwap, kRhythmParam, kRhythmCmd, kSeqCmd, kSeqAdd, kSeqRemove, kPartInstall };
  struct Event {
    Ev type = Ev::kAllOff;
    uint8_t a = 0, b = 0;
    int16_t instrument = 0;
    int32_t value = 0;
    float f = 0.f;
    const SamplerProgram *program = nullptr;
    Instrument *inst = nullptr;
    int part = 255;
  };

  void post(const Event &e);
  void handle(const Event &e);
  void onTick();
  void renderSegment(float *out, uint32_t frames);
  bool postProgram(int instrument, std::unique_ptr<SamplerProgram> p);

  std::unique_ptr<FileSource> files_;
  std::vector<std::unique_ptr<Instrument>> instruments_;
  std::unique_ptr<MasterFx> fx_;
  std::unique_ptr<Rhythm> rhythm_;
  std::unique_ptr<Sequencer> seq_;
  int romplerIndex_ = -1, samplerIndex_ = -1;

  std::mutex postMutex_;
  SpscQueue<Event, 1024> events_;
  SpscQueue<const SamplerProgram *, 64> retired_;

  // Parts (voice snapshots for the sequencer). Owned on the control side; the
  // audio thread only holds raw pointers and hands replaced ones back.
  struct PartOwner {
    std::unique_ptr<Instrument> inst;
    std::shared_ptr<const SamplerProgram> program;
  };
  std::mutex ctlMutex_;
  std::array<PartOwner, Sequencer::kParts> partOwner_;
  std::vector<PartOwner> retiringParts_;
  std::array<uint32_t, Sequencer::kParts> partAge_{};
  uint32_t partClock_ = 0;
  int currentPartCtl_ = -1;
  SpscQueue<Instrument *, 64> retiredParts_;
  // Sample programs are shared by the live instrument and any parts using them.
  std::unordered_map<const SamplerProgram *, std::shared_ptr<const SamplerProgram>> programRefs_;
  std::array<std::shared_ptr<const SamplerProgram>, 16> liveProgram_;
  std::array<Instrument *, Sequencer::kParts> parts_{};  // audio thread

  // audio-thread state
  int active_ = 0;
  int fading_ = -1;
  uint32_t fadeFrames_ = 0;
  float gain_ = 0.8f;
  float expression_ = 0.f, bend_ = 0.f;
  std::vector<float> mono_, monoFade_, partBuf_, stereo_;

  // Transport: one clock at Sequencer::kPpq ticks per beat for rhythm and sequencer.
  bool running_ = false;
  int64_t tick_ = 0;
  double toNextTick_ = 0.0;

  std::atomic<int> selected_{0};
  std::atomic<int> activeVoices_{0};
};

}  // namespace fk
