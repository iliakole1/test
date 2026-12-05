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

int main() {
  mkdir("out", 0755);
  Synth synth(std::make_unique<StdioFileSource>(kAssets));
  std::printf("%d instruments, %d fx params\n", synth.instrumentCount(), synth.fxParamCount());
  testSfzParser();
  testInstruments(synth);
  testPresetsAllSound(synth);
  testSamplerTuning(synth);
  testRomPacks(synth);
  testLoopSeams(synth);
  testProgramSwapUnderLoad(synth);
  std::printf(g_fail ? "\n%d FAILED\n" : "\nall passed\n", g_fail);
  return g_fail ? 1 : 0;
}
