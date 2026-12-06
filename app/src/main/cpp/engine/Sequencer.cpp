#include "Sequencer.h"

#include <algorithm>

#include "Instrument.h"

namespace fk {

Sequencer::Sequencer() {
  open_.fill(-1);
  for (auto &r : sounding_) r.fill(0);
  snapNotes_.reserve(kMaxNotes);
}

void Sequencer::pushUndo() {
  undo_[undoHead_] = patterns_[current_];
  undoPattern_[undoHead_] = current_;
  undoHead_ = (undoHead_ + 1) % kUndoLevels;
  undoCount_ = std::min(undoCount_ + 1, kUndoLevels);
}

void Sequencer::startPlaying(int64_t atTick) {
  playing_ = true;
  countIn_ = false;
  pendingStart_ = -1;
  start_ = atTick;
  pos_ = 0;
  touch();
}

void Sequencer::transportStarted(int64_t tick) { now_ = tick; }

void Sequencer::command(int cmd, int value) {
  switch (cmd) {
    case kPlayStop:
      if (playing_ || pendingStart_ != -1) {
        closeOpenNotes();
        playing_ = recording_ = countIn_ = false;
        pendingStart_ = -1;
        countInLeft_ = 0;
      } else {
        pendingStart_ = -2;  // next bar line (tick 0 if the transport is stopped)
        countInLeft_ = 0;
      }
      break;
    case kRecord:
      if (recording_) {
        closeOpenNotes();
        recording_ = false;
        if (!playing_) {  // stopped during the count-in
          pendingStart_ = -1;
          countIn_ = false;
          countInLeft_ = 0;
        }
      } else {
        pushUndo();
        recording_ = true;
        if (!playing_ && pendingStart_ == -1) {
          pendingStart_ = -2;
          // One bar of clicks first, unless the drums are already counting.
          countInLeft_ = transportRunning_ ? 0 : 1;
        }
      }
      break;
    case kPattern:
      if (value < 0 || value >= kPatterns) break;
      closeOpenNotes();
      if (playing_) queued_ = value;
      else current_ = value;
      break;
    case kBars:
      if (value >= 0 && value < 4) patterns_[current_].bars = kBarChoices[value];
      break;
    case kQuantize:
      if (value >= 0 && value < 5) quantize_ = value;
      break;
    case kUndo:
      if (undoCount_ > 0) {
        closeOpenNotes();
        undoHead_ = (undoHead_ + kUndoLevels - 1) % kUndoLevels;
        patterns_[undoPattern_[undoHead_]] = undo_[undoHead_];
        --undoCount_;
      }
      break;
    case kClear:
      closeOpenNotes();
      pushUndo();
      patterns_[current_].count = 0;
      break;
    case kSnap: {
      // Quantize what is already there, to the chosen grid (1/16 when quantize is off).
      closeOpenNotes();
      pushUndo();
      Pattern &p = patterns_[current_];
      const int q = kQuantizeTicks[quantize_] > 0 ? kQuantizeTicks[quantize_] : kQuantizeTicks[2];
      const int len = std::max(1, patternTicks(p));
      for (int i = 0; i < p.count; ++i) {
        SeqNote &n = p.notes[i];
        n.start = static_cast<uint16_t>((((n.start + q / 2) / q) * q) % len);
        if (n.length > q / 2) n.length = static_cast<uint16_t>(std::max(q, ((n.length + q / 2) / q) * q));
      }
      break;
    }
    default: break;
  }
  touch();
}

void Sequencer::addNote(int start, int note, int length, int velocity, int part) {
  Pattern &p = patterns_[current_];
  if (p.count >= kMaxNotes || note < 0 || note > 127) return;
  closeOpenNotes();
  pushUndo();
  SeqNote n;
  n.start = static_cast<uint16_t>(std::clamp(start, 0, patternTicks(p) - 1));
  n.length = static_cast<uint16_t>(std::max(1, length));
  n.note = static_cast<uint8_t>(note);
  n.velocity = static_cast<uint8_t>(std::clamp(velocity, 1, 127));
  n.part = static_cast<uint8_t>(part);
  p.notes[p.count++] = n;
  touch();
}

void Sequencer::removeNote(int start, int note) {
  Pattern &p = patterns_[current_];
  for (int i = 0; i < p.count; ++i) {
    const SeqNote &n = p.notes[i];
    if (n.note == note && start >= n.start && start < n.start + std::max<int>(n.length, 1)) {
      closeOpenNotes();
      pushUndo();
      for (int k = i; k < p.count - 1; ++k) p.notes[k] = p.notes[k + 1];
      --p.count;
      touch();
      return;
    }
  }
}

void Sequencer::liveNoteOn(uint8_t note, uint8_t velocity) {
  if (!recording_ || !playing_) return;
  Pattern &p = patterns_[current_];
  const int len = patternTicks(p);
  if (p.count >= kMaxNotes || len <= 0) return;
  const int q = kQuantizeTicks[quantize_];
  int start = pos_;
  bool skip = false;
  if (q > 0) {
    start = ((pos_ + q / 2) / q) * q;
    if (start >= len) start = 0;          // wraps to the top: plays next pass anyway
    else skip = start > pos_;             // snapped just ahead of the playhead
  }
  SeqNote n;
  n.start = static_cast<uint16_t>(start);
  n.length = 0;
  n.note = note;
  n.velocity = velocity;
  n.skipOnce = skip ? 1 : 0;
  n.part = recordPart_;
  if (open_[note] >= 0) liveNoteOff(note);
  open_[note] = static_cast<int16_t>(p.count);
  openRaw_[note] = pos_;
  p.notes[p.count++] = n;
  touch();
}

void Sequencer::liveNoteOff(uint8_t note) {
  const int idx = open_[note];
  if (idx < 0) return;
  open_[note] = -1;
  Pattern &p = patterns_[current_];
  if (idx >= p.count) return;
  const int len = std::max(1, patternTicks(p));
  int held = ((pos_ - openRaw_[note]) % len + len) % len;
  const int q = kQuantizeTicks[quantize_];
  held = std::max(held, q > 0 ? q / 2 : 6);
  p.notes[idx].length = static_cast<uint16_t>(std::min(held, len));
  touch();
}

void Sequencer::closeOpenNotes() {
  for (int n = 0; n < 128; ++n)
    if (open_[n] >= 0) liveNoteOff(static_cast<uint8_t>(n));
}

void Sequencer::stopAll(Instrument &live, Instrument *const *parts) {
  for (int r = 0; r <= kParts; ++r) {
    for (int n = 0; n < 128; ++n) {
      if (sounding_[r][n] > 0) {
        resolve(r < kParts ? static_cast<uint8_t>(r) : kLivePart, live, parts)->noteOff(static_cast<uint8_t>(n));
        sounding_[r][n] = 0;
      }
    }
  }
}

void Sequencer::tick(int64_t tick, bool barLine, int beatsPerBar, Instrument &live, Instrument *const *parts) {
  now_ = tick;
  beatsPerBar_ = std::max(1, beatsPerBar);

  if (pendingStart_ == -2 && barLine) {
    if (countInLeft_ > 0) {
      --countInLeft_;
      countIn_ = true;
      touch();
    } else {
      startPlaying(tick);
    }
  }

  // Note-offs first, so a repeated note retriggers cleanly.
  for (int r = 0; r <= kParts; ++r) {
    for (int n = 0; n < 128; ++n) {
      if (sounding_[r][n] > 0 && --sounding_[r][n] == 0)
        resolve(r < kParts ? static_cast<uint8_t>(r) : kLivePart, live, parts)->noteOff(static_cast<uint8_t>(n));
    }
  }
  if (!playing_) return;

  int len = patternTicks(patterns_[current_]);
  int pos = static_cast<int>((tick - start_) % len);
  if (pos == 0 && tick != start_ && queued_ >= 0) {
    // Pattern change waits for the loop to come round.
    current_ = queued_;
    queued_ = -1;
    start_ = tick;
    len = patternTicks(patterns_[current_]);
    touch();
  }
  pos_ = pos;
  livePos_.store(pos, std::memory_order_relaxed);

  Pattern &p = patterns_[current_];
  for (int i = 0; i < p.count; ++i) {
    SeqNote &s = p.notes[i];
    if (s.start != pos || s.start >= len) continue;
    if (s.skipOnce) {
      s.skipOnce = 0;
      continue;
    }
    if (open_[s.note] == i) continue;  // the one being recorded right now
    Instrument *out = resolve(s.part, live, parts);
    int32_t &left = sounding_[row(s.part)][s.note];
    if (left > 0) out->noteOff(s.note);
    out->noteOn(s.note, s.velocity);
    left = std::max<int>(1, s.length ? s.length : kQuantizeTicks[2]);
  }
}

void Sequencer::publish() {
  if (!dirty_) return;
  std::unique_lock<std::mutex> lock(snapMutex_, std::try_to_lock);
  if (!lock.owns_lock()) return;  // the UI is reading; try again next block
  const Pattern &p = patterns_[current_];
  snapNotes_.assign(p.notes.begin(), p.notes.begin() + p.count);  // capacity reserved: no allocation
  SeqInfo &i = snapInfo_;
  i.playing = playing_;
  i.recording = recording_;
  i.pending = pendingStart_ != -1;
  i.countIn = countIn_;
  i.pattern = queued_ >= 0 ? queued_ : current_;
  i.bars = p.bars;
  i.quantize = quantize_;
  i.beatsPerBar = beatsPerBar_;
  i.patternTicks = patternTicks(p);
  for (int k = 0; k < kPatterns; ++k) i.filled[k] = patterns_[k].count > 0;
  i.version = version_;
  i.canUndo = undoCount_ > 0;
  uint32_t used = 0;
  auto mark = [&used](const Pattern &q) {
    for (int k = 0; k < q.count; ++k)
      if (q.notes[k].part < kParts) used |= 1u << q.notes[k].part;
  };
  for (const auto &q : patterns_) mark(q);
  for (int k = 0; k < undoCount_; ++k) mark(undo_[(undoHead_ + kUndoLevels - 1 - k) % kUndoLevels]);
  i.usedParts = used;
  dirty_ = false;
}

int Sequencer::snapshot(std::vector<SeqNote> &notes, SeqInfo &info) {
  std::lock_guard<std::mutex> lock(snapMutex_);
  notes = snapNotes_;
  info = snapInfo_;
  info.position = livePos_.load(std::memory_order_relaxed);
  return info.version;
}

}  // namespace fk
