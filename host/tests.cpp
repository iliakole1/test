/*
 * Host test harness: builds the exact engine sources the app ships and checks
 * what can be checked without a phone. Writes listenable WAVs to host/out/.
 *
 *   make -C host test
 *
 * Passing here means the DSP and file handling behave. It says nothing about
 * Oboe latency, touch handling or how the Fold reports its posture.
 */
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <memory>
#include <string>
#include <sys/stat.h>
#include <vector>

#include "../app/src/main/cpp/engine/Chords.h"
#include "../app/src/main/cpp/engine/Effects.h"
#include "../app/src/main/cpp/engine/Sequencer.h"
#include "../app/src/main/cpp/engine/Sfz.h"
#include "../app/src/main/cpp/engine/Synth.h"
#include "../app/src/main/cpp/engine/Wav.h"

using namespace fk;

static int g_fail = 0;
#define CHECK(cond, ...)                         \
  do {                                           \
    if (!(cond)) {                               \
      ++g_fail;                                  \
      std::printf("  FAIL %s: ", #cond);         \
      std::printf(__VA_ARGS__);                  \
      std::printf("\n");                         \
    }                                            \
  } while (0)

static const char *kAssets = "../app/src/main/assets";

struct Stats {
  float peak = 0.f, rms = 0.f;
  bool finite = true;
};

static Stats stats(const std::vector<float> &v, size_t from = 0, size_t to = SIZE_MAX) {
  Stats s;
  to = std::min(to, v.size());
  double acc = 0;
  for (size_t i = from; i < to; ++i) {
    if (!std::isfinite(v[i])) s.finite = false;
    s.peak = std::max(s.peak, std::fabs(v[i]));
    acc += double(v[i]) * v[i];
  }
  s.rms = to > from ? static_cast<float>(std::sqrt(acc / (to - from))) : 0.f;
  return s;
}

/* Renders `seconds` of stereo, returns the left channel. */
static std::vector<float> renderSeconds(Synth &synth, float seconds) {
  const uint32_t frames = static_cast<uint32_t>(seconds * 48000.f);
  std::vector<float> st(frames * 2), left(frames);
  for (uint32_t done = 0; done < frames; done += 192) {  // odd callback size on purpose
    const uint32_t n = std::min<uint32_t>(192, frames - done);
    synth.render(st.data() + 2 * done, n);
  }
  for (uint32_t i = 0; i < frames; ++i) left[i] = st[2 * i];
  return left;
}

/* Fundamental of a clean tone from rising zero crossings (interpolated). */
static float pitchHz(const std::vector<float> &x, size_t from, size_t len) {
  double first = -1, last = -1;
  int count = 0;
  for (size_t i = from + 1; i < from + len; ++i) {
    if (x[i - 1] < 0.f && x[i] >= 0.f) {
      const double t = (i - 1) + x[i - 1] / double(x[i - 1] - x[i]);
      if (first < 0) first = t;
      else ++count;
      last = t;
    }
  }
  return count > 0 ? static_cast<float>(48000.0 * count / (last - first)) : 0.f;
}

static void testInstruments(Synth &synth) {
  std::printf("instruments\n");
  for (int i = 0; i < synth.instrumentCount(); ++i) {
    const Instrument &inst = synth.instrument(i);
    if (i == synth.romplerIndex() || i == synth.samplerIndex()) continue;  // need content first
    synth.allNotesOff();
    synth.selectInstrument(i);
    renderSeconds(synth, 3.5f);  // let the previous instrument's tail go
    synth.noteOn(60, 100);
    synth.noteOn(64, 90);
    synth.noteOn(67, 80);
    auto held = renderSeconds(synth, 1.0f);
    synth.noteOff(60);
    synth.noteOff(64);
    synth.noteOff(67);
    auto tail = renderSeconds(synth, 6.0f);
    Stats h = stats(held), t = stats(tail, tail.size() - 4800);
    std::printf("  %-8s %-8s peak %.2f rms %.3f  tail %.5f  params %d presets %d\n", inst.name(),
                inst.family(), h.peak, h.rms, t.rms, inst.paramCount(), inst.presetCount());
    CHECK(h.finite && t.finite, "%s produced NaN/inf", inst.name());
    CHECK(h.rms > 0.01f, "%s is silent", inst.name());
    CHECK(h.peak <= 1.0f, "%s clips (%.2f)", inst.name(), h.peak);
    CHECK(t.rms < 0.01f, "%s did not release (%.4f)", inst.name(), t.rms);
    std::string path = std::string("out/") + inst.name() + ".wav";
    std::vector<float> both(held);
    both.insert(both.end(), tail.begin(), tail.begin() + 48000 * 2);
    writeWav16(path, both.data(), static_cast<uint32_t>(both.size()), 48000);
  }
}

static void testPresetsAllSound(Synth &synth) {
  std::printf("presets\n");
  for (int i = 0; i < synth.instrumentCount(); ++i) {
    const Instrument &inst = synth.instrument(i);
    if (inst.presetParam() < 0) continue;
    synth.selectInstrument(i);
    for (int p = 0; p < inst.presetCount(); ++p) {
      synth.allNotesOff();
      renderSeconds(synth, 3.5f);
      synth.setParam(i, inst.presetParam(), p);
      synth.noteOn(57, 100);
      auto held = renderSeconds(synth, 0.6f);
      synth.noteOff(57);
      Stats s = stats(held);
      CHECK(s.rms > 0.005f && s.finite && s.peak <= 1.f, "%s/%s rms %.4f peak %.2f", inst.name(),
            inst.presetName(p), s.rms, s.peak);
    }
    synth.setParam(i, inst.presetParam(), inst.param(inst.presetParam()).init);
  }
}

static void testSamplerTuning(Synth &synth) {
  std::printf("sampler tuning\n");
  // 440 Hz sine, 1 s, at 44.1 kHz so the sample-rate conversion is exercised too.
  const uint32_t sr = 44100;
  std::vector<float> sine(sr);
  for (uint32_t i = 0; i < sr; ++i) sine[i] = 0.5f * std::sin(2.f * 3.14159265f * 440.f * i / sr);
  writeWav16("out/sine440.wav", sine.data(), sr, sr);

  std::string err;
  CHECK(synth.loadUserSample("out/sine440.wav", 69, &err), "load: %s", err.c_str());
  synth.selectInstrument(synth.samplerIndex());
  // Dry signal: chorus and reverb would smear the pitch estimate.
  for (int i = 0; i < synth.fxParamCount(); ++i)
    if (std::string(synth.fxParam(i).id) == "MIX") synth.setFxParam(i, 0);
  renderSeconds(synth, 3.5f);
  synth.collectGarbage();
  for (int note : {69, 81, 57, 76}) {
    synth.noteOn(static_cast<uint8_t>(note), 127);
    auto x = renderSeconds(synth, 0.3f);
    synth.noteOff(static_cast<uint8_t>(note));
    renderSeconds(synth, 0.5f);
    const float expect = 440.f * std::pow(2.f, (note - 69) / 12.f);
    const float got = pitchHz(x, 4800, 4096);
    writeWav16("out/tune-" + std::to_string(note) + ".wav", x.data(), static_cast<uint32_t>(x.size()), 48000);
    const float cents = 1200.f * std::log2(got / expect);
    std::printf("  note %d expect %.1f Hz got %.1f Hz (%+.1f cents)\n", note, expect, got, cents);
    CHECK(std::fabs(cents) < 3.f, "note %d off by %.1f cents", note, cents);
  }
  for (int i = 0; i < synth.fxParamCount(); ++i) synth.setFxParam(i, synth.fxParam(i).init);
}

static void testSfzParser() {
  std::printf("sfz parser\n");
  std::vector<float> s(4800, 0.1f);
  writeWav16("out/flat a.wav", s.data(), 4800, 48000, 1000, 3000);
  FILE *f = std::fopen("out/test.sfz", "w");
  std::fputs("// comment\n#define $LO 48\n<control> default_path=\n"
             "<global> ampeg_release=0.5 /* block\ncomment */ volume=-6\n"
             "<group> lovel=1 hivel=64\n"
             "<region> sample=flat a.wav lokey=$LO hikey=c4 pitch_keycenter=c4\n"
             "<region> sample=flat a.wav key=c#4 loop_mode=one_shot\n"
             "<group> lovel=65\n<region> sample=flat a.wav lokey=48 hikey=72 trigger=release\n"
             "<region> sample=missing.wav\n",
             f);
  std::fclose(f);
  StdioFileSource files;
  std::string err;
  auto p = loadSfz(files, "out/test.sfz", &err);
  CHECK(p != nullptr, "parse failed: %s", err.c_str());
  if (!p) return;
  CHECK(p->zones.size() == 2, "zones %zu", p->zones.size());
  const Zone &a = p->zones[0];
  CHECK(a.loKey == 48 && a.hiKey == 60 && a.rootKey == 60, "keys %d %d %d", a.loKey, a.hiKey, a.rootKey);
  CHECK(a.hiVel == 64, "hivel %d", a.hiVel);
  CHECK(a.loopMode == LoopMode::kLoopContinuous && a.loopStart == 1000 && a.loopEnd == 3000,
        "file loop not picked up");
  CHECK(std::fabs(a.gain - 0.501f) < 0.01f, "volume %.3f", a.gain);
  CHECK(std::fabs(p->env.releaseMs - 500.f) < 1.f, "release %.1f", p->env.releaseMs);
  const Zone &b = p->zones[1];
  CHECK(b.loKey == 61 && b.hiKey == 61 && b.loopMode == LoopMode::kOneShot, "key/one_shot");
  CHECK(a.sample.get() == b.sample.get(), "sample not shared");
}

static void testRomPacks(Synth &synth) {
  std::printf("rom packs\n");
  const char *packs[] = {"roms/baked-rhodes/baked-rhodes.sfz", "roms/baked-organ/baked-organ.sfz",
                         "roms/baked-fm-bells/baked-fm-bells.sfz", "roms/baked-pt20/baked-pt20.sfz"};
  synth.selectInstrument(synth.romplerIndex());
  for (const char *pk : packs) {
    std::string err;
    bool ok = synth.loadRomplerProgram(std::string("asset:") + pk, &err);
    CHECK(ok, "%s: %s", pk, err.c_str());
    if (!ok) continue;
    renderSeconds(synth, 0.05f);
    synth.collectGarbage();
    std::vector<float> all;
    for (int note : {40, 52, 60, 64, 67, 79, 88}) {
      synth.noteOn(static_cast<uint8_t>(note), 100);
      auto x = renderSeconds(synth, 0.5f);
      synth.noteOff(static_cast<uint8_t>(note));
      auto y = renderSeconds(synth, 0.25f);
      Stats s = stats(x);
      CHECK(s.rms > 0.005f && s.peak <= 1.f && s.finite, "%s note %d rms %.4f", pk, note, s.rms);
      all.insert(all.end(), x.begin(), x.end());
      all.insert(all.end(), y.begin(), y.end());
    }
    std::string name = std::string(pk);
    name = "out/rompler-" + name.substr(name.find_last_of('/') + 1) + ".wav";
    writeWav16(name, all.data(), static_cast<uint32_t>(all.size()), 48000);
    std::printf("  %s ok\n", pk);
  }
}

static void testProgramSwapUnderLoad(Synth &synth) {
  std::printf("program swap while playing\n");
  synth.selectInstrument(synth.romplerIndex());
  for (int k = 0; k < 20; ++k) {
    synth.noteOn(static_cast<uint8_t>(48 + k), 100);
    synth.loadRomplerProgram(k % 2 ? "asset:roms/baked-organ/baked-organ.sfz"
                                   : "asset:roms/baked-rhodes/baked-rhodes.sfz");
    auto x = renderSeconds(synth, 0.02f);
    CHECK(stats(x).finite, "NaN after swap %d", k);
    synth.collectGarbage();
  }
  synth.allNotesOff();
}

/* A held looped note must not click each time it wraps: the largest
 * sample-to-sample jump after the loop starts may not dwarf the typical one. */
static void testLoopSeams(Synth &synth) {
  std::printf("loop seams\n");
  for (int i = 0; i < synth.fxParamCount(); ++i)
    if (std::string(synth.fxParam(i).id) == "MIX") synth.setFxParam(i, 0);
  synth.selectInstrument(synth.romplerIndex());
  for (const char *pk : {"asset:roms/baked-organ/baked-organ.sfz", "asset:roms/baked-pt20/baked-pt20.sfz"}) {
    synth.loadRomplerProgram(pk);
    renderSeconds(synth, 1.0f);
    synth.collectGarbage();
    for (int note : {45, 62, 77}) {
      synth.noteOn(static_cast<uint8_t>(note), 100);
      auto x = renderSeconds(synth, 4.0f);
      synth.noteOff(static_cast<uint8_t>(note));
      renderSeconds(synth, 1.0f);
      // Before the loop (straight render) vs after it has wrapped many times.
      auto maxJump = [&](size_t from, size_t to) {
        float m = 0.f;
        for (size_t k = from + 1; k < to; ++k) m = std::max(m, std::fabs(x[k] - x[k - 1]));
        return m;
      };
      const float before = maxJump(2400, 24000), after = maxJump(48000, x.size());
      std::printf("  %-40s note %d  max jump looped/unlooped %.2f\n", pk, note, after / before);
      CHECK(after < before * 1.25f, "%s note %d clicks at the loop (%.2f)", pk, note, after / before);
    }
  }
  for (int i = 0; i < synth.fxParamCount(); ++i) synth.setFxParam(i, synth.fxParam(i).init);
}

static void renderFrames(Synth &synth, uint32_t frames) {
  std::vector<float> st(256 * 2);
  for (uint32_t done = 0; done < frames; done += 256) synth.render(st.data(), std::min<uint32_t>(256, frames - done));
}

static void testChords() {
  std::printf("chord recognition\n");
  struct Case { std::vector<int> notes; bool casio; const char *expect; };
  const Case cases[] = {
      {{60}, true, "C"}, {{55, 60}, true, "Cm"}, {{50, 55, 60}, true, "C7"}, {{48, 50, 55, 60}, true, "Cm7"},
      {{64, 67, 72}, false, "C"}, {{57, 60, 64}, false, "Am"}, {{60, 64, 67, 70}, false, "C7"},
      {{60, 63, 66}, false, "Cdim"}, {{60, 64}, false, "C"}, {{60, 64, 67, 69}, false, "C6"},
      {{55, 59, 62, 65}, false, "G7"}, {{62, 65, 69, 72}, false, "Dm7"}, {{60, 65, 67}, false, "Csus4"},
      {{48}, false, "C"},
  };
  for (const Case &c : cases) {
    Chord ch = c.casio ? casioChord(c.notes.data(), (int)c.notes.size())
                       : fingeredChord(c.notes.data(), (int)c.notes.size());
    CHECK(chordName(ch) == c.expect, "%s got %s want %s", c.casio ? "casio" : "fingered",
          chordName(ch).c_str(), c.expect);
  }
}

static int rp(const Rhythm &r, const char *id) {
  for (int i = 0; i < Rhythm::paramCount(); ++i)
    if (std::string(Rhythm::param(i).id) == id) return i;
  return -1;
}

static void testRhythm(Synth &synth) {
  std::printf("rhythm\n");
  const Rhythm &r = synth.rhythm();
  synth.selectInstrument(0);
  synth.setRhythmParam(rp(r, "SYNC"), 0);
  synth.setRhythmParam(rp(r, "TMPO"), 120);
  synth.setRhythmParam(rp(r, "ACMP"), Rhythm::kAccompCasio);

  // Timing: at 120 bpm in sixteenths a step is exactly 6000 samples.
  synth.setRhythmParam(rp(r, "STYL"), 0);
  synth.rhythmCommand(Rhythm::kStartStop);
  renderFrames(synth, 6000 * 4 + 1);
  CHECK(r.playing(), "did not start");
  CHECK(r.stepIndex() == 4, "step %d after one beat, want 4", r.stepIndex());
  renderFrames(synth, 6000 * 12);
  CHECK(r.stepIndex() == 0, "step %d after one bar, want 0 (wrapped)", r.stepIndex());

  // A key in the chord zone sets the chord and never reaches the instrument.
  synth.noteOn(43, 100);
  synth.noteOn(48, 100);  // G2 left of C3: Casio Chord reads Cm
  renderFrames(synth, 256);
  CHECK(chordName(r.chord()) == "Cm", "chord %s want Cm", chordName(r.chord()).c_str());
  synth.noteOff(43);
  synth.noteOff(48);
  renderFrames(synth, 256);
  CHECK(chordName(r.chord()) == "Cm", "chord dropped on release (%s)", chordName(r.chord()).c_str());

  // Every style plays, stays in range, and changes chord cleanly.
  std::vector<float> demo;
  for (int st = 0; st < (int)Rhythm::options(rp(r, "STYL")).size(); ++st) {
    synth.setRhythmParam(rp(r, "STYL"), st);
    synth.noteOn(53, 100); synth.noteOff(53);  // F
    auto a = renderSeconds(synth, 2.0f);
    synth.noteOn(55, 100); synth.noteOff(55);  // G
    auto b = renderSeconds(synth, 2.0f);
    a.insert(a.end(), b.begin(), b.end());
    Stats s = stats(a);
    std::printf("  %-11s rms %.3f peak %.2f\n", Rhythm::options(0)[st].c_str(), s.rms, s.peak);
    CHECK(s.finite && s.rms > 0.02f && s.peak <= 1.f, "style %d rms %.3f peak %.2f", st, s.rms, s.peak);
    demo.insert(demo.end(), a.begin(), a.end());
  }
  writeWav16("out/rhythm-styles.wav", demo.data(), (uint32_t)demo.size(), 48000);

  // Bass and chords sound on their own (drums muted), and stay silent with no chord parts.
  synth.setRhythmParam(rp(r, "STYL"), 0);
  synth.setRhythmParam(rp(r, "RVOL"), 0);
  synth.setRhythmParam(rp(r, "CVOL"), 0);
  auto bassOnly = renderSeconds(synth, 2.0f);
  synth.setRhythmParam(rp(r, "BVOL"), 0);
  synth.setRhythmParam(rp(r, "CVOL"), 100);
  auto chordsOnly = renderSeconds(synth, 2.0f);
  std::printf("  bass alone rms %.3f, chords alone rms %.3f\n", stats(bassOnly).rms, stats(chordsOnly).rms);
  CHECK(stats(bassOnly).rms > 0.01f, "bass silent");
  CHECK(stats(chordsOnly).rms > 0.01f, "chords silent");
  for (const char *id : {"RVOL", "BVOL", "CVOL"}) synth.setRhythmParam(rp(r, id), Rhythm::param(rp(r, id)).init);

  // Fill, then stop.
  synth.rhythmCommand(Rhythm::kFill);
  renderSeconds(synth, 2.5f);
  synth.rhythmCommand(Rhythm::kStartStop);
  renderSeconds(synth, 3.0f);
  CHECK(!r.playing(), "did not stop");

  // Sync start: arms, then the first chord key starts it.
  synth.setRhythmParam(rp(r, "SYNC"), 1);
  synth.rhythmCommand(Rhythm::kStartStop);
  renderFrames(synth, 4800);
  CHECK(r.armed() && !r.playing(), "sync did not arm");
  synth.noteOn(50, 100);
  renderFrames(synth, 256);
  CHECK(r.playing() && !r.armed(), "sync did not start on a chord key");
  synth.noteOff(50);
  synth.rhythmCommand(Rhythm::kStartStop);

  // Accompaniment off: low keys play the instrument again.
  synth.setRhythmParam(rp(r, "ACMP"), Rhythm::kAccompOff);
  renderSeconds(synth, 3.0f);
  synth.noteOn(45, 100);
  auto x = renderSeconds(synth, 0.5f);
  synth.noteOff(45);
  CHECK(stats(x).rms > 0.01f, "low key silent with accomp off");
  for (int i = 0; i < Rhythm::paramCount(); ++i) synth.setRhythmParam(i, Rhythm::param(i).init);
  renderSeconds(synth, 3.0f);
}

static void testEffects() {
  std::printf("delay + reverb\n");
  // Synced 1/8 at 120 bpm: the first echo lands 250 ms (12000 samples) later.
  Delay d;
  d.setTempo(120.f);
  d.setParam(Delay::P_SYNC, 3);
  d.setParam(Delay::P_MIX, 100);
  d.setParam(Delay::P_PINGPONG, 0);
  d.setParam(Delay::P_FEEDBACK, 50);
  std::vector<float> buf(2 * 48000 * 2, 0.f);
  // Let the delay time glide to its target before the impulse.
  std::vector<float> warm(2 * 48000, 0.f);
  d.process(warm.data(), 48000);
  buf[0] = buf[1] = 1.f;
  d.process(buf.data(), 96000);
  size_t peakAt = 1;
  for (size_t i = 100; i < 48000; ++i)
    if (std::fabs(buf[2 * i]) > std::fabs(buf[2 * peakAt])) peakAt = i;
  std::printf("  first echo at %zu samples (want ~12000)\n", peakAt);
  CHECK(peakAt > 11900 && peakAt < 12100, "echo at %zu", peakAt);

  Reverb r;
  std::vector<float> x(2 * 48000 * 4, 0.f);
  for (int i = 0; i < 480; ++i) x[2 * i] = x[2 * i + 1] = 0.5f * std::sin(i * 0.3f);
  r.process(x.data(), 48000 * 4);
  float early = 0.f, late = 0.f;
  bool finite = true;
  for (size_t i = 4800; i < 24000; ++i) early = std::max(early, std::fabs(x[2 * i]));
  for (size_t i = 48000 * 3; i < 48000 * 4; ++i) { late = std::max(late, std::fabs(x[2 * i])); finite &= std::isfinite(x[2 * i]); }
  std::printf("  reverb tail %.4f early, %.6f after 3 s\n", early, late);
  CHECK(finite && early > 0.005f && late < early * 0.05f, "reverb early %.4f late %.6f", early, late);
}

static void testOggPacks(Synth &synth) {
  std::printf("ogg rompler packs\n");
  synth.selectInstrument(synth.romplerIndex());
  for (const char *pk : {"asset:roms/mt-m300a/M300 Strings A.sfz", "asset:roms/mt-flute/MK2 Flute.sfz",
                         "asset:roms/mt-grandpiano/Splendid Grand.sfz"}) {
    std::string err;
    bool ok = synth.loadRomplerProgram(pk, &err);
    CHECK(ok, "%s: %s", pk, err.c_str());
    renderSeconds(synth, 0.05f);
    synth.collectGarbage();
    std::vector<float> all;
    for (int note : {36, 55, 60, 67, 84}) {
      synth.noteOn(static_cast<uint8_t>(note), 100);
      auto a = renderSeconds(synth, 0.6f);
      synth.noteOff(static_cast<uint8_t>(note));
      Stats s = stats(a);
      CHECK(s.rms > 0.005f && s.finite && s.peak <= 1.f, "%s note %d rms %.4f", pk, note, s.rms);
      all.insert(all.end(), a.begin(), a.end());
    }
    std::string name = std::string("out/") + (std::strrchr(pk, '/') + 1) + ".wav";
    writeWav16(name, all.data(), (uint32_t)all.size(), 48000);
    std::printf("  %s ok\n", pk);
  }
}

/* Records which notes the sequencer plays, and on which tick. */
struct Probe : Instrument {
  std::vector<std::pair<int64_t, int>> on, off;
  int64_t now = 0;
  const char *name() const override { return "probe"; }
  const char *family() const override { return "test"; }
  int paramCount() const override { return 0; }
  const ParamInfo &param(int) const override { static ParamInfo p{"", "", 0, 0, 0, ""}; return p; }
  void setParam(int, int32_t) override {}
  void noteOn(uint8_t n, uint8_t) override { on.push_back({now, n}); }
  void noteOff(uint8_t n) override { off.push_back({now, n}); }
  void allNotesOff() override {}
  void setBend(float) override {}
  void process(float *o, uint32_t f) override { std::fill(o, o + f, 0.f); }
  int activeVoices() const override { return 0; }
};

static void testSequencer() {
  std::printf("sequencer\n");
  const int ppq = Sequencer::kPpq, bar = 4 * ppq;
  Sequencer seq;
  Probe probe;
  int64_t t = 0;
  auto run = [&](int ticks) {
    for (int i = 0; i < ticks; ++i, ++t) {
      probe.now = t;
      seq.tick(t, t % bar == 0, 4, probe, nullptr);
    }
  };
  // Record with a one-bar count-in (no drums running), 1 bar long, 1/16 quantize.
  seq.command(Sequencer::kBars, 0);
  seq.command(Sequencer::kQuantize, 2);
  seq.setTransportRunning(false);
  seq.command(Sequencer::kRecord, 0);
  run(bar / 2);
  CHECK(seq.countingIn(), "no count-in");
  run(bar / 2);  // bar line: recording starts at t = bar
  run(ppq + 3);  // a little late for beat 2
  seq.liveNoteOn(60, 100);
  run(ppq / 2);
  seq.liveNoteOff(60);
  run(ppq / 2 - 5);  // just early for beat 3 (snaps ahead: must not double this pass)
  seq.liveNoteOn(64, 90);
  run(ppq);
  seq.liveNoteOff(64);
  seq.command(Sequencer::kRecord, 0);  // stop recording, keep looping
  seq.publish();
  std::vector<SeqNote> notes;
  SeqInfo info;
  seq.snapshot(notes, info);
  CHECK(notes.size() == 2, "notes %zu", notes.size());
  if (notes.size() == 2) {
    CHECK(notes[0].start == ppq && notes[0].note == 60, "first at %d", notes[0].start);
    CHECK(notes[1].start == 2 * ppq && notes[1].note == 64, "second at %d", notes[1].start);
    CHECK(std::abs(notes[0].length - ppq / 2) <= 6, "length %d", notes[0].length);
  }
  // The early note must not have played in its own pass.
  int earlyPlays = 0;
  for (auto &e : probe.on) if (e.second == 64) ++earlyPlays;
  CHECK(earlyPlays == 0, "early note doubled (%d)", earlyPlays);

  // Next pass plays both, exactly on the grid.
  probe.on.clear();
  const int64_t loopStart = ((t - bar) / bar + 1) * bar + bar;  // next loop start after recording began at `bar`
  run(static_cast<int>(loopStart - t) + bar);
  std::vector<int64_t> at60, at64;
  for (auto &e : probe.on) (e.second == 60 ? at60 : at64).push_back((e.first - bar) % bar);
  CHECK(!at60.empty() && at60.back() == ppq, "60 not on beat 2");
  CHECK(!at64.empty() && at64.back() == 2 * ppq, "64 not on beat 3");

  // Overdub, then undo takes back only that pass.
  seq.command(Sequencer::kRecord, 0);
  run(ppq * 3 - static_cast<int>((t - bar) % bar) + bar);  // somewhere in the next pass
  seq.liveNoteOn(67, 80);
  run(10);
  seq.liveNoteOff(67);
  seq.command(Sequencer::kRecord, 0);
  seq.publish();
  seq.snapshot(notes, info);
  CHECK(notes.size() == 3, "after overdub %zu", notes.size());
  seq.command(Sequencer::kUndo, 0);
  seq.publish();
  seq.snapshot(notes, info);
  CHECK(notes.size() == 2, "after undo %zu", notes.size());

  // Editing, pattern switch on the loop, stop silences everything.
  seq.addNote(3 * ppq, 72, ppq, 100);
  seq.publish();
  seq.snapshot(notes, info);
  CHECK(notes.size() == 3, "add %zu", notes.size());
  seq.removeNote(3 * ppq + 10, 72);
  seq.publish();
  seq.snapshot(notes, info);
  CHECK(notes.size() == 2, "remove %zu", notes.size());
  seq.command(Sequencer::kPattern, 1);
  run(bar * 2);
  seq.publish();
  seq.snapshot(notes, info);
  CHECK(info.pattern == 1 && notes.empty() && info.filled[0] == 1, "pattern switch");
  seq.command(Sequencer::kPlayStop, 0);
  seq.stopAll(probe, nullptr);
  CHECK(!seq.wantsTransport(), "did not stop");
}

/* Recording through the whole Synth, from a stopped transport: count-in,
 * then a played note lands in the pattern. (The bug this guards: the
 * transport never started for a pending recording.) */
static void testSeqRecordFromStopped(Synth &synth) {
  std::printf("seq record from stopped\n");
  std::vector<SeqNote> notes;
  SeqInfo info;
  synth.selectInstrument(0);
  synth.seqCommand(Sequencer::kPattern, 3);
  synth.seqCommand(Sequencer::kRecord, 0);
  renderFrames(synth, 4800);
  synth.seqSnapshot(notes, info);
  CHECK(info.countIn && !info.playing, "no count-in (countIn %d playing %d)", info.countIn, info.playing);
  renderFrames(synth, 48000 * 2);  // a bar at 112 bpm is 2.14 s
  renderFrames(synth, 4800);
  synth.seqSnapshot(notes, info);
  CHECK(info.playing && info.recording, "recording did not start (playing %d)", info.playing);
  synth.noteOn(62, 100);
  renderFrames(synth, 9600);
  synth.noteOff(62);
  renderFrames(synth, 4800);
  synth.seqSnapshot(notes, info);
  CHECK(notes.size() == 1 && notes[0].note == 62 && notes[0].length > 0, "played note not recorded (%zu)", notes.size());
  synth.seqCommand(Sequencer::kPlayStop, 0);
  synth.seqCommand(Sequencer::kClear, 0);
  synth.seqCommand(Sequencer::kPattern, 0);
  renderSeconds(synth, 0.5f);
}

/* Notes keep the voice they were recorded with: record with FM6, switch to
 * the organ and record more, then switch to a silent voice (the empty
 * Sampler). Playback must still sound, from both parts. */
static void testPartsKeepVoices(Synth &synth) {
  std::printf("parts keep their voice\n");
  std::vector<SeqNote> notes;
  SeqInfo info;
  for (int i = 0; i < synth.fxParamCount(); ++i)
    if (std::string(synth.fxParam(i).id) == "MIX") synth.setFxParam(i, 0);
  synth.seqCommand(Sequencer::kPattern, 2);
  synth.seqCommand(Sequencer::kBars, 0);
  synth.selectInstrument(0);  // FM6
  renderFrames(synth, 2400);
  const int partA = synth.capturePart();
  synth.seqCommand(Sequencer::kRecord, 0);
  renderFrames(synth, 48000 * 2 + 9600);  // count-in, then into the loop
  synth.noteOn(60, 110);
  renderFrames(synth, 4800);
  synth.noteOff(60);
  renderFrames(synth, 2400);
  synth.selectInstrument(4);  // Organ
  renderFrames(synth, 2400);
  const int partB = synth.capturePart();
  renderFrames(synth, 2400);
  synth.noteOn(67, 110);
  renderFrames(synth, 4800);
  synth.noteOff(67);
  synth.seqCommand(Sequencer::kRecord, 0);
  renderFrames(synth, 2400);
  synth.seqSnapshot(notes, info);
  CHECK(notes.size() == 2, "notes %zu", notes.size());
  if (notes.size() == 2) {
    CHECK(partA != partB, "same part for two voices");
    CHECK(notes[0].part == partA && notes[1].part == partB, "parts %d %d (want %d %d)", notes[0].part, notes[1].part, partA, partB);
  }
  CHECK(info.usedParts == ((1u << partA) | (1u << partB)), "used mask %x", info.usedParts);
  synth.selectInstrument(synth.samplerIndex());  // nothing loaded: silent live voice
  float peak = 0.f;
  for (int k = 0; k < 6; ++k) peak = std::max(peak, stats(renderSeconds(synth, 0.4f)).peak);
  std::printf("  playback peak with a silent live voice: %.3f\n", peak);
  CHECK(peak > 0.02f, "parts did not play (peak %.4f)", peak);
  // A third capture must not steal a slot that notes still use.
  const int partC = synth.capturePart();
  CHECK(partC != partA && partC != partB, "capture reused a slot in use (%d)", partC);
  synth.collectGarbage();
  synth.seqCommand(Sequencer::kPlayStop, 0);
  synth.seqCommand(Sequencer::kClear, 0);
  synth.seqCommand(Sequencer::kPattern, 0);
  for (int i = 0; i < synth.fxParamCount(); ++i) synth.setFxParam(i, synth.fxParam(i).init);
  renderSeconds(synth, 0.5f);
}

static void testSnap() {
  std::printf("snap\n");
  Sequencer seq;
  seq.command(Sequencer::kBars, 0);
  seq.command(Sequencer::kQuantize, 0);  // quantize off: snap uses 1/16
  seq.addNote(25, 60, 20, 100);
  seq.addNote(70, 62, 30, 100);
  seq.command(Sequencer::kSnap, 0);
  seq.publish();
  std::vector<SeqNote> notes;
  SeqInfo info;
  seq.snapshot(notes, info);
  CHECK(notes.size() == 2 && notes[0].start == 24 && notes[1].start == 72, "snap %d %d", notes.size() ? notes[0].start : -1, notes.size() > 1 ? notes[1].start : -1);
  seq.command(Sequencer::kUndo, 0);
  seq.publish();
  seq.snapshot(notes, info);
  CHECK(notes.size() == 2 && notes[0].start == 25, "snap undo %d", notes.size() ? notes[0].start : -1);
}

/* Rhythm running: a sequencer started mid-bar waits for the bar line. */
static void testTransportSync(Synth &synth) {
  std::printf("transport sync\n");
  const Rhythm &r = synth.rhythm();
  synth.setRhythmParam(rp(r, "SYNC"), 0);
  synth.setRhythmParam(rp(r, "TMPO"), 120);
  synth.setRhythmParam(rp(r, "STYL"), 0);
  synth.rhythmCommand(Rhythm::kStartStop);
  renderFrames(synth, 6000 * 5);  // 1.25 beats in
  synth.seqCommand(Sequencer::kPlayStop, 0);
  std::vector<SeqNote> notes;
  SeqInfo info;
  renderFrames(synth, 6000 * 2);
  synth.seqSnapshot(notes, info);
  CHECK(info.pending && !info.playing, "seq should wait for the bar line");
  renderFrames(synth, 6000 * 10);  // past the bar line at 16 steps
  synth.seqSnapshot(notes, info);
  CHECK(info.playing, "seq did not start on the bar");
  CHECK(r.stepIndex() == (info.position / 24) % 16, "rhythm step %d vs seq pos %d", r.stepIndex(), info.position);
  synth.seqCommand(Sequencer::kPlayStop, 0);
  synth.rhythmCommand(Rhythm::kStartStop);
  renderSeconds(synth, 3.f);
  for (int i = 0; i < Rhythm::paramCount(); ++i) synth.setRhythmParam(i, Rhythm::param(i).init);
}

int main() {
  mkdir("out", 0755);
  Synth synth(std::make_unique<StdioFileSource>(kAssets));
  std::printf("%d instruments, %d fx params\n", synth.instrumentCount(), synth.fxParamCount());
  testSfzParser();
  testChords();
  testEffects();
  testSequencer();
  testSnap();
  testInstruments(synth);
  testPresetsAllSound(synth);
  testSamplerTuning(synth);
  testRomPacks(synth);
  testLoopSeams(synth);
  testProgramSwapUnderLoad(synth);
  testRhythm(synth);
  testOggPacks(synth);
  testTransportSync(synth);
  testSeqRecordFromStopped(synth);
  testPartsKeepVoices(synth);
  std::printf(g_fail ? "\n%d FAILED\n" : "\nall passed\n", g_fail);
  return g_fail ? 1 : 0;
}
