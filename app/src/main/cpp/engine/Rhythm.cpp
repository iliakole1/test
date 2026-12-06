#include "Rhythm.h"

#include <algorithm>
#include <cstring>

#include "units/osc/casio/pt20.h"
#include "units/osc/dx/dsp.h"

namespace fk {

/*
 * One bar per style. Every string is one character per step:
 *   drums   '.' rest, ':' ghost, 'o' normal, 'X' accent
 *   bass    '.' rest, 'R' root, '3' third, 'F' fifth, '6' sixth, 'b' flat 7th, 'O' octave
 *   chords  '.' rest, 'c' short stab, 'C' held until the next hit
 * An empty string means the part is silent in that style.
 */
struct RhythmStyle {
  const char *name;
  int steps;         // per bar
  int stepsPerBeat;  // 4 = sixteenths, 3 = triplet eighths
  const char *kick, *snare, *chh, *ohh, *rim, *tom, *cowbell, *cymbal;
  const char *bass, *chord;
};

namespace {

// clang-format off
const RhythmStyle kStyles[] = {
  {"Rock", 16, 4,
   "X...o...X.o.o...", "....X.......X...", "o.o.o.o.o.o.o.o.", "", "", "", "", "",
   "R...R...F...R.O.", "C.......C.......",},
  {"8 Beat", 16, 4,
   "X......oX.o.....", "....X.......X...", "X.o.X.o.X.o.X.o.", "", "", "", "", "",
   "R.....R.F.....F.", "c..c..c.c..c..c.",},
  {"16 Beat", 16, 4,
   "X..o..o.X.o...o.", "....X..:....X..:", "XoooXoooXoooXooo", "", "", "", "", "",
   "R..R..R.F..F..O.", "..c..c....c..c..",},
  {"Disco", 16, 4,
   "X...X...X...X...", "....X.......X...", "o...o...o...o...", "..o...o...o...o.", "", "", "", "",
   "R.O.R.O.R.O.R.O.", "..c...c...c...c.",},
  {"Slow Rock", 12, 3,
   "X.....o.o...", "......X.....", "XooXooXooXoo", "", "", "", "", "",
   "R.....F.....", "C.....C.....",},
  {"Swing", 12, 3,
   "o...........", "........:...", "...o.....o..", "", "", "", "", "X..o.oX..o.o",
   "R..3..F..6..", "...c.....c..",},
  {"Waltz", 12, 4,
   "X...........", "", "....o...o...", "", "", "", "", "",
   "R.......F...", "....c...c...",},
  {"Bossa Nova", 16, 4,
   "X..oX..oX..oX..o", "", "oooooooooooooooo", "", "X..X..X...X..X..", "", "", "",
   "R..FR..FR..FR..F", "c..c..c...c..c..",},
  {"Samba", 16, 4,
   "X..oX..oX..oX..o", "", "XoooXoooXoooXooo", "", ".o.o.oo..o.o.oo.", "", "o...o...o.o.o...", "",
   "R..FR..FR..FR..F", ".c.c..c..c.c..c.",},
  {"March", 16, 4,
   "X.......X.......", "X.o.X.ooX.o.X.oo", "", "", "", "", "", "o.......o.......",
   "R.......F.......", "....c.......c...",},
  {"Reggae", 16, 4,
   "........X.......", "", "o.o.o.o.o.o.o.o.", "", "........X.......", "", "", "",
   "R.....R.F...F.O.", "....c.......c...",},
  {"Beguine", 16, 4,
   "X.......X.......", "", "o.o.o.o.o.o.o.o.", "", "X..X..X.....X...", "......o.....o...", "", "",
   "R.....F.R.....F.", "...c.c.....c.c..",},
};

// Fills replace the drums for the bar they land in.
const RhythmStyle kFill16 = {"fill", 16, 4,
   "X.......X.......", "........oooXoXXX", "o.o.o.o.........", "", "", "....X.X...o.o...", "", "", "", ""};
const RhythmStyle kFill12 = {"fill", 12, 3,
   "X.....X.....", "......ooXoXX", "o.o.o.......", "", "", "...X.X......", "", "", "", ""};
// clang-format on

constexpr int kNumStyles = sizeof(kStyles) / sizeof(kStyles[0]);

const ParamInfo kParams[Rhythm::P_COUNT] = {
    {"STYL", "Style", 0, kNumStyles - 1, 0, "strings"},
    {"TMPO", "Tempo", 40, 240, 112, "bpm"},
    {"RVOL", "Drums", 0, 100, 70, "percent"},
    {"ACMP", "Accomp", 0, 2, 0, "strings"},
    {"SPLT", "Split", 36, 72, 55, "note"},
    {"BVOL", "Bass", 0, 100, 70, "percent"},
    {"CVOL", "Chords", 0, 100, 55, "percent"},
    {"CTON", "Chord tone", 0, Pt20Engine::kNumTones - 1, 0, "strings"},
    {"SYNC", "Sync start", 0, 1, 1, "onoff"},
    {"LOFI", "Drum lo-fi", 0, 100, 45, "percent"},
};

float vel(char c) { return c == 'X' ? 1.f : c == 'o' ? 0.62f : c == ':' ? 0.3f : 0.f; }
char at(const char *pattern, int step) {
  return (pattern && std::strlen(pattern) > static_cast<size_t>(step)) ? pattern[step] : '.';
}

}  // namespace

const ParamInfo &Rhythm::param(int i) { return kParams[i]; }

std::vector<std::string> Rhythm::options(int i) {
  std::vector<std::string> v;
  if (i == P_STYLE)
    for (const auto &s : kStyles) v.emplace_back(s.name);
  if (i == P_ACCOMP) v = {"Off", "Casio Chord", "Fingered"};
  if (i == P_CHORD_TONE) v = {"Piano", "Organ", "Violin", "Flute", "Horn", "Fantasy", "Mellow"};
  return v;
}

Rhythm::Rhythm() : bass_(std::make_unique<DxEngine>()), chords_(std::make_unique<Pt20Engine>()) {
  bass_->init();
  bass_->setParam(DxEngine::P_PRESET, DxEngine::kBass);
  bass_->setParam(DxEngine::P_VOICES, 2);
  chords_->init(Pt20Engine::kPiano);
  tmp_.assign(512, 0.f);
  chordNotes_.reserve(8);
  for (int i = 0; i < P_COUNT; ++i) setParam(i, kParams[i].init);
}

Rhythm::~Rhythm() = default;

int Rhythm::stepsPerBar() const { return kStyles[style_].steps; }
int Rhythm::stepsPerBeat() const { return kStyles[style_].stepsPerBeat; }

Chord Rhythm::chord() const {
  const int c = chordCode_.load(std::memory_order_relaxed);
  if (c < 0) return {};
  return {c >> 4, static_cast<ChordType>(c & 15)};
}

void Rhythm::setParam(int i, int32_t v) {
  if (i < 0 || i >= P_COUNT) return;
  v = std::clamp(v, kParams[i].min, kParams[i].max);
  values_[i].store(v, std::memory_order_relaxed);
  switch (i) {
    case P_STYLE:
      style_ = v;
      if (step_ >= stepsPerBar()) step_ = 0;
      break;
    case P_TEMPO: tempo_ = static_cast<float>(v); break;
    case P_DRUMS: drumVol_ = v * 0.01f; break;
    case P_ACCOMP:
      accomp_ = v;
      if (accomp_ == kAccompOff) {
        releaseChord();
        if (bassNote_ >= 0) bass_->noteOff(static_cast<uint8_t>(bassNote_));
        bassNote_ = -1;
      }
      updateChord();
      break;
    case P_SPLIT: split_ = v; break;
    case P_BASS: bassVol_ = v * 0.01f; break;
    case P_CHORDS: chordVol_ = v * 0.01f; break;
    case P_CHORD_TONE:
      if (v != chordTone_) {
        chordTone_ = v;
        chords_->init(v);
        chordNotes_.clear();
      }
      break;
    case P_SYNC:
      sync_ = v != 0;
      if (!sync_ && armed_) armed_ = false;
      break;
    case P_LOFI: drums_.setLofi(v * 0.01f); break;
    default: break;
  }
  armedFlag_.store(armed_ || startPending_, std::memory_order_relaxed);
}

void Rhythm::command(int cmd) {
  if (cmd == kStartStop) {
    if (playing_) stop();
    else if (armed_) armed_ = false;   // second press cancels a waiting sync start
    else if (startPending_) startPending_ = false;
    else if (sync_) armed_ = true;
    else startPending_ = true;
  } else if (cmd == kFill) {
    if (playing_) fillPending_ = true;
    else startPending_ = true;
  }
  armedFlag_.store(armed_ || startPending_, std::memory_order_relaxed);
}

void Rhythm::begin() {
  playing_ = true;
  armed_ = false;
  startPending_ = false;
  step_ = 0;
  fillPending_ = fillActive_ = false;
  crashNext_ = false;
  playingFlag_.store(true, std::memory_order_relaxed);
  armedFlag_.store(false, std::memory_order_relaxed);
}

void Rhythm::stop() {
  playing_ = false;
  startPending_ = false;
  armedFlag_.store(armed_, std::memory_order_relaxed);
  releaseChord();
  if (bassNote_ >= 0) bass_->noteOff(static_cast<uint8_t>(bassNote_));
  bassNote_ = -1;
  playingFlag_.store(false, std::memory_order_relaxed);
}

void Rhythm::notePlayed() {
  if (armed_) {
    armed_ = false;
    startPending_ = true;  // the transport starts it (now, or on the next bar)
    armedFlag_.store(true, std::memory_order_relaxed);
  }
}

void Rhythm::zoneNoteOn(uint8_t note) {
  zoneHeld_.set(note);
  zoneOwned_.set(note);
  updateChord();
  notePlayed();
}

void Rhythm::zoneNoteOff(uint8_t note) {
  zoneHeld_.reset(note);
  zoneOwned_.reset(note);
  // Casio behaviour: the chord stays when you lift your hand. Only a new
  // chord replaces it, so nothing changes here until the next key goes down.
}

void Rhythm::updateChord() {
  if (accomp_ == kAccompOff) {
    chord_ = {};
  } else {
    int held[128];
    int n = 0;
    for (int i = 0; i < 128; ++i)
      if (zoneHeld_.test(i)) held[n++] = i;
    if (n > 0) {
      chord_ = accomp_ == kAccompCasio ? casioChord(held, n) : fingeredChord(held, n);
    }
  }
  chordCode_.store(chord_.valid() ? (chord_.root << 4) | static_cast<int>(chord_.type) : -1,
                   std::memory_order_relaxed);
}

int Rhythm::bassRoot() const {
  int r = 36 + chord_.root;  // C2..B2
  if (r > 43) r -= 12;       // keep it from climbing out of bass range
  return r;
}

void Rhythm::playBass(char c) {
  if (!chord_.valid() || accomp_ == kAccompOff) return;
  if (c == '.') {
    if (bassNote_ >= 0 && ++bassHeldSteps_ >= 3) {
      bass_->noteOff(static_cast<uint8_t>(bassNote_));
      bassNote_ = -1;
    }
    return;
  }
  const auto &iv = chordIntervals(chord_.type);
  int offset = 0;
  switch (c) {
    case '3': offset = iv[1]; break;
    case 'F': offset = iv.size() > 2 ? iv[2] : 7; break;
    case '6': offset = 9; break;
    case 'b': offset = 10; break;
    case 'O': offset = 12; break;
    default: offset = 0; break;
  }
  if (bassNote_ >= 0) bass_->noteOff(static_cast<uint8_t>(bassNote_));
  bassNote_ = bassRoot() + offset;
  bassHeldSteps_ = 0;
  bass_->noteOn(static_cast<uint8_t>(bassNote_), 100);
}

void Rhythm::releaseChord() {
  for (int n : chordNotes_) chords_->noteOff(static_cast<uint8_t>(n));
  chordNotes_.clear();
}

void Rhythm::playChord(char c) {
  if (!chord_.valid() || accomp_ == kAccompOff) return;
  if (c == '.') {
    ++chordHeldSteps_;
    if (!chordNotes_.empty() && chordShort_ && chordHeldSteps_ >= 1) releaseChord();
    return;
  }
  releaseChord();
  // Close voicing with the lowest note between F3 and E4.
  int base = 53 + ((chord_.root - 53 % 12) + 12) % 12;
  for (int iv : chordIntervals(chord_.type)) {
    chordNotes_.push_back(base + iv);
    chords_->noteOn(static_cast<uint8_t>(base + iv), 90);
  }
  chordShort_ = c == 'c';
  chordHeldSteps_ = 0;
}

void Rhythm::playDrums(const RhythmStyle &s, int step, bool fill) {
  const RhythmStyle &d = fill ? (s.steps == 12 ? kFill12 : kFill16) : s;
  // Fills take over from halfway through the bar.
  const bool useFill = fill && step >= s.steps / 2;
  const RhythmStyle &p = useFill ? d : s;
  const char *parts[] = {p.kick, p.snare, p.chh, p.ohh, p.rim, p.tom, p.cowbell, p.cymbal};
  for (int i = 0; i < static_cast<int>(Drum::kCount); ++i) {
    const float v = vel(at(parts[i], step));
    if (v > 0.f) drums_.trigger(static_cast<Drum>(i), v);
  }
}

void Rhythm::tick(int stepInBar) {
  if (!playing_) return;
  const RhythmStyle &s = kStyles[style_];
  step_ = stepInBar % s.steps;
  if (step_ == 0) {
    fillActive_ = fillPending_;
    fillPending_ = false;
    if (crashNext_) {
      drums_.trigger(Drum::kCymbal, 1.f);
      crashNext_ = false;
    }
  }
  playDrums(s, step_, fillActive_);
  playBass(at(s.bass, step_));
  playChord(at(s.chord, step_));
  stepFlag_.store(step_, std::memory_order_relaxed);
  if (step_ == s.steps - 1 && fillActive_) crashNext_ = true;
}

void Rhythm::process(float *out, uint32_t frames) {
  uint32_t done = 0;
  while (done < frames) {
    const uint32_t n = std::min<uint32_t>(frames - done, static_cast<uint32_t>(tmp_.size()));
    std::fill(tmp_.begin(), tmp_.begin() + n, 0.f);
    drums_.process(tmp_.data(), n);
    for (uint32_t i = 0; i < n; ++i) out[done + i] += tmp_[i] * drumVol_;

    bass_->process(tmp_.data(), n);
    for (uint32_t i = 0; i < n; ++i) out[done + i] += tmp_[i] * bassVol_ * 0.8f;

    chords_->process(tmp_.data(), n);
    for (uint32_t i = 0; i < n; ++i) out[done + i] += tmp_[i] * chordVol_ * 0.6f;
    done += n;
  }
}

}  // namespace fk
