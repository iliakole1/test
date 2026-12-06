#pragma once

/*
 * A classic home-keyboard rhythm section: preset styles of drums, bass and
 * chord comping, driven by the chord you hold in the lower lanes (the chord
 * zone, everything below the split note).
 *
 *   Start/Stop, Sync start (arms, then starts on the first note you play),
 *   Fill (drum fill to the end of the bar, crash on the next downbeat),
 *   Casio Chord / Fingered chord recognition, tempo, part volumes.
 *
 * Bass is the nts1 FM6 "BASS" patch, chords are the nts1 PT-20 engine — the
 * same Casio tones you can play on the keys — and the drums are DrumKit.
 * Runs entirely on the audio thread; parameters arrive through Synth.
 */

#include <atomic>
#include <bitset>
#include <memory>
#include <string>
#include <vector>

#include "Chords.h"
#include "DrumKit.h"
#include "ParamInfo.h"

class DxEngine;
class Pt20Engine;

namespace fk {

struct RhythmStyle;

class Rhythm {
 public:
  enum ParamId {
    P_STYLE = 0, P_TEMPO, P_DRUMS, P_ACCOMP, P_SPLIT, P_BASS, P_CHORDS, P_CHORD_TONE, P_SYNC, P_LOFI,
    P_COUNT
  };
  enum Accomp { kAccompOff = 0, kAccompCasio, kAccompFingered };
  enum Command { kStartStop = 0, kFill };

  Rhythm();
  ~Rhythm();

  // ---- description (any thread) -------------------------------------------
  static int paramCount() { return P_COUNT; }
  static const ParamInfo &param(int i);
  /* Names for "strings" parameters (style, accomp mode, chord tone). */
  static std::vector<std::string> options(int i);
  int32_t value(int i) const { return values_[i].load(std::memory_order_relaxed); }

  // ---- UI-readable state ---------------------------------------------------
  bool playing() const { return playingFlag_.load(std::memory_order_relaxed); }
  bool armed() const { return armedFlag_.load(std::memory_order_relaxed); }
  int stepIndex() const { return stepFlag_.load(std::memory_order_relaxed); }
  int stepsPerBar() const;
  int stepsPerBeat() const;
  Chord chord() const;

  // ---- audio thread --------------------------------------------------------
  void setParam(int i, int32_t v);
  void command(int cmd);
  /* True if this note belongs to the chord zone instead of the instrument. */
  bool claims(uint8_t note) const { return accomp_ != kAccompOff && note < split_; }
  bool owns(uint8_t note) const { return zoneOwned_.test(note); }
  void zoneNoteOn(uint8_t note);
  void zoneNoteOff(uint8_t note);
  /* Any note played on the keys; starts an armed (sync) rhythm. */
  void notePlayed();
  /* Adds the rhythm section's audio into `out`. Timing comes from tick(). */
  void process(float *out, uint32_t frames);

  // ---- driven by Synth's transport (audio thread) ------------------------
  /* Waiting to start on the transport's next bar line. */
  bool startPending() const { return startPending_; }
  void begin();
  /* One rhythm step, `stepInBar` counted from the bar line. */
  void tick(int stepInBar);
  /* Metronome click for recording without drums. */
  void click(bool accent) { drums_.trigger(accent ? Drum::kCowbell : Drum::kRim, accent ? 0.8f : 0.6f); }
  int beatsPerBar() const { return stepsPerBar() / stepsPerBeat(); }
  float tempo() const { return tempo_; }

 private:
  void stop();
  void playDrums(const RhythmStyle &s, int step, bool fill);
  void playBass(char c);
  void playChord(char c);
  void releaseChord();
  void updateChord();
  int bassRoot() const;

  std::unique_ptr<DxEngine> bass_;
  std::unique_ptr<Pt20Engine> chords_;
  DrumKit drums_;
  std::vector<float> tmp_;

  int style_ = 0, accomp_ = kAccompOff, split_ = 55, chordTone_ = 0;
  float tempo_ = 112.f, drumVol_ = 0.7f, bassVol_ = 0.7f, chordVol_ = 0.55f;
  bool sync_ = true;

  bool playing_ = false, armed_ = false;
  int step_ = 0;
  bool startPending_ = false;
  bool fillPending_ = false, fillActive_ = false, crashNext_ = false;

  std::bitset<128> zoneHeld_;
  std::bitset<128> zoneOwned_;  // notes whose note-off must come back here
  Chord chord_;
  int bassNote_ = -1;
  int bassHeldSteps_ = 0;
  std::vector<int> chordNotes_;
  int chordHeldSteps_ = 0;
  bool chordShort_ = false;

  std::atomic<int32_t> values_[P_COUNT]{};
  std::atomic<bool> playingFlag_{false}, armedFlag_{false};
  std::atomic<int> stepFlag_{0};
  std::atomic<int> chordCode_{-1};
};

}  // namespace fk
