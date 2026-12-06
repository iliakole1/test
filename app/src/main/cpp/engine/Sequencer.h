#pragma once

/*
 * Koala-style looping sequencer. Press record, play, and what you play loops;
 * keep recording to layer more on top (overdub); undo takes back the last
 * pass. Four patterns, 1-8 bars each, input quantize. Notes play through
 * whatever instrument is selected.
 *
 * Timing: Synth's transport calls tick() 96 times per beat (PPQ 96), the same
 * clock that drives the rhythm section, so the two never drift.
 *
 * Threading: everything here runs on the audio thread. The UI reads a copy
 * of the current pattern through snapshot(), which the audio thread refreshes
 * with try_lock and never waits for.
 */

#include <array>
#include <atomic>
#include <cstdint>
#include <mutex>
#include <vector>

namespace fk {

class Instrument;

struct SeqNote {
  uint16_t start = 0;   // ticks from the pattern start
  uint16_t length = 0;  // ticks
  uint8_t note = 60;
  uint8_t velocity = 100;
  uint8_t skipOnce = 0;  // recorded just ahead of the playhead: don't replay it this pass
  uint8_t part = 255;    // which voice snapshot plays it (Synth's parts); 255 = the live instrument
};

/* What the UI shows, refreshed on the audio thread. */
struct SeqInfo {
  int playing = 0, recording = 0, pending = 0, countIn = 0;
  int pattern = 0, bars = 2, quantize = 2, beatsPerBar = 4;
  int position = 0, patternTicks = 0;
  int filled[4] = {0, 0, 0, 0};
  int version = 0;
  int canUndo = 0;
  uint32_t usedParts = 0;  // bit per part slot that any note (or undo step) still uses
};

class Sequencer {
 public:
  static constexpr int kPpq = 96;
  static constexpr int kPatterns = 4;
  static constexpr int kMaxNotes = 1024;
  static constexpr int kUndoLevels = 8;
  static constexpr int kQuantizeTicks[] = {0, 48, 24, 32, 12};  // off, 1/8, 1/16, 1/8T, 1/32
  static constexpr int kBarChoices[] = {1, 2, 4, 8};
  static constexpr int kParts = 24;
  static constexpr uint8_t kLivePart = 255;

  enum Command { kPlayStop = 0, kRecord, kPattern, kBars, kQuantize, kUndo, kClear, kSnap };

  Sequencer();

  // ---- audio thread -------------------------------------------------------
  void command(int cmd, int value);
  void addNote(int start, int note, int length, int velocity, int part = kLivePart);
  /* The voice snapshot that notes recorded from now on belong to. */
  void setRecordPart(int part) { recordPart_ = static_cast<uint8_t>(part); }
  void removeNote(int start, int note);

  /* Called by the transport on each tick. `barLine` = this tick starts a bar. */
  void tick(int64_t tick, bool barLine, int beatsPerBar, Instrument &live, Instrument *const *parts);
  /* Transport (re)starting from zero. */
  void transportStarted(int64_t tick);
  /* A key played live, at the current tick. */
  void liveNoteOn(uint8_t note, uint8_t velocity);
  void liveNoteOff(uint8_t note);
  void stopAll(Instrument &live, Instrument *const *parts);

  void setTransportRunning(bool running) { transportRunning_ = running; }
  bool wantsTransport() const { return playing_ || pendingStart_ != -1; }
  bool countingIn() const { return countIn_; }
  bool recording() const { return recording_; }

  /* Copies state to the UI side if it can do so without waiting. */
  void publish();

  // ---- any thread ---------------------------------------------------------
  /* The UI's copy of the current pattern. Returns its version. */
  int snapshot(std::vector<SeqNote> &notes, SeqInfo &info);

 private:
  struct Pattern {
    int bars = 2;
    int count = 0;
    std::array<SeqNote, kMaxNotes> notes{};
  };

  int patternTicks(const Pattern &p) const { return p.bars * beatsPerBar_ * kPpq; }
  void pushUndo();
  void startPlaying(int64_t atTick);
  void closeOpenNotes();
  void touch() { ++version_; dirty_ = true; }

  std::array<Pattern, kPatterns> patterns_{};
  std::array<Pattern, kUndoLevels> undo_{};
  std::array<int, kUndoLevels> undoPattern_{};
  int undoCount_ = 0, undoHead_ = 0;

  int current_ = 0, queued_ = -1, quantize_ = 0;  // quantize is optional: off until asked for
  int beatsPerBar_ = 4;
  bool playing_ = false, recording_ = false, countIn_ = false;
  int64_t pendingStart_ = -1;  // -1: none, -2: next bar line
  int countInLeft_ = 0;
  bool transportRunning_ = false;
  int64_t start_ = 0, now_ = 0;
  int pos_ = 0;

  std::array<int16_t, 128> open_{};    // recording: index of the note being held, -1 = none
  std::array<int, 128> openRaw_{};     // where (unquantized) that note went down
  // playback: ticks left before note-off, per part (last row = live), 0 = silent
  std::array<std::array<int32_t, 128>, kParts + 1> sounding_{};
  uint8_t recordPart_ = kLivePart;
  Instrument *resolve(uint8_t part, Instrument &live, Instrument *const *parts) const {
    return part < kParts && parts && parts[part] ? parts[part] : &live;
  }
  static int row(uint8_t part) { return part < kParts ? part : kParts; }

  int version_ = 0;
  bool dirty_ = true;

  std::mutex snapMutex_;
  std::vector<SeqNote> snapNotes_;
  SeqInfo snapInfo_;
  std::atomic<int> livePos_{0};
};

}  // namespace fk
