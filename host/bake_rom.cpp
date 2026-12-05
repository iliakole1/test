/*
 * Bakes the starter Rompler packs by rendering the nts1 engines into
 * multisamples. That way the app ships with playable ROMs that are entirely
 * ours (GPLv3 like the engines), and the Rompler path is exercised end to end
 * with real SFZ + WAV files, the same way a downloaded library would be.
 *
 *   make -C host bake     # writes app/src/main/assets/roms/<pack>/
 *
 * Sustaining sounds get a crossfaded loop baked into the file (smpl chunk and
 * loop_start/loop_end in the SFZ), so they hold forever on a short sample.
 */
#include <cmath>
#include <cstdio>
#include <functional>
#include <string>
#include <sys/stat.h>
#include <vector>

#include "../app/src/main/cpp/engine/Instrument.h"
#include "../app/src/main/cpp/engine/Instruments.h"
#include "../app/src/main/cpp/engine/Wav.h"

using namespace fk;

struct Pack {
  const char *id;
  const char *instrument;  // Instrument::name()
  int preset;              // -1: keep default
  std::vector<std::pair<const char *, int>> params;  // param id -> value
  int lo, hi, step;
  float holdSec;   // how long the key is held while rendering
  float maxSec;    // hard cap on sample length
  bool loop;       // bake a sustain loop
  float release;   // SFZ ampeg_release, seconds
};

static Instrument *find(std::vector<std::unique_ptr<Instrument>> &v, const char *name) {
  for (auto &i : v)
    if (std::string(i->name()) == name) return i.get();
  return nullptr;
}

static void setById(Instrument &inst, const char *id, int value) {
  for (int p = 0; p < inst.paramCount(); ++p)
    if (std::string(inst.param(p).id) == id) inst.setParam(p, value);
}

/* Bakes a crossfaded loop over [ls, le]: the tail fades into the material just
 * before the loop start, so the jump back is seamless. */
static void crossfadeLoop(std::vector<float> &x, uint32_t ls, uint32_t le, uint32_t fade) {
  for (uint32_t j = 0; j < fade; ++j) {
    const float t = static_cast<float>(j) / fade;
    // Linear, not equal-power: the loop is period-aligned, so the two signals
    // are correlated and an equal-power fade would swell by up to 3 dB.
    const float a = 1.f - t, b = t;
    const uint32_t dst = le - fade + 1 + j;
    const uint32_t src = ls - fade + 1 + j;
    x[dst] = x[dst] * a + x[src] * b;
  }
}

int main(int argc, char **argv) {
  const std::string root = argc > 1 ? argv[1] : "../app/src/main/assets/roms";
  auto instruments = makeInstruments();

  const std::vector<Pack> packs = {
      {"baked-rhodes", "E-Piano", 0, {{"VOIC", 1}}, 36, 96, 6, 2.2f, 2.4f, false, 0.4f},
      {"baked-organ", "Organ", 0, {{"VOIC", 1}, {"VIB", 0}, {"PERC", 0}}, 36, 96, 6, 1.2f, 1.2f, true, 0.08f},
      {"baked-fm-bells", "FM6", 0, {{"VOIC", 1}}, 48, 96, 6, 2.4f, 2.6f, false, 1.2f},
      {"baked-pt20", "PT-20", 5, {{"VOIC", 1}, {"VIB", 0}}, 36, 96, 6, 1.0f, 1.0f, true, 0.25f},
  };

  for (const Pack &pk : packs) {
    Instrument *inst = find(instruments, pk.instrument);
    if (!inst) {
      std::fprintf(stderr, "no instrument %s\n", pk.instrument);
      return 1;
    }
    if (pk.preset >= 0 && inst->presetParam() >= 0) inst->setParam(inst->presetParam(), pk.preset);
    for (auto &kv : pk.params) setById(*inst, kv.first, kv.second);

    const std::string dir = root + "/" + pk.id;
    mkdir(root.c_str(), 0755);
    mkdir(dir.c_str(), 0755);
    std::string sfz = "// Baked by host/bake_rom.cpp from the nts1 " + std::string(pk.instrument) +
                      " engine. GPLv3, like the engine.\n<control> default_path=samples/\n<global> ampeg_attack=0.002 ampeg_release=" +
                      std::to_string(pk.release) + "\n";
    mkdir((dir + "/samples").c_str(), 0755);
    size_t bytes = 0;

    for (int note = pk.lo; note <= pk.hi; note += pk.step) {
      const uint32_t total = static_cast<uint32_t>(pk.maxSec * 48000);
      const uint32_t hold = static_cast<uint32_t>(pk.holdSec * 48000);
      std::vector<float> x(total, 0.f);
      inst->allNotesOff();
      std::vector<float> flush(4800);
      for (int k = 0; k < 40 && inst->activeVoices(); ++k) inst->process(flush.data(), 4800);
      inst->noteOn(static_cast<uint8_t>(note), 100);
      for (uint32_t done = 0; done < total; done += 64) {
        if (done >= hold) inst->noteOff(static_cast<uint8_t>(note));
        inst->process(x.data() + done, std::min<uint32_t>(64, total - done));
      }
      inst->noteOff(static_cast<uint8_t>(note));

      // Trim decaying sounds once they are 60 dB down.
      uint32_t len = total;
      if (!pk.loop) {
        float peak = 0.f;
        for (float v : x) peak = std::max(peak, std::fabs(v));
        const float floor = peak * 0.001f;
        while (len > 4800 && std::fabs(x[len - 1]) < floor) --len;
        for (uint32_t i = 0; i < 480 && i < len; ++i) x[len - 1 - i] *= i / 480.f;  // tiny fade
      }
      x.resize(len);

      // Normalise every sample to the same peak so the zones match in level.
      float peak = 0.f;
      for (float v : x) peak = std::max(peak, std::fabs(v));
      const float g = peak > 0.f ? 0.7f / peak : 1.f;
      for (float &v : x) v *= g;

      int64_t ls = -1, le = -1;
      if (pk.loop) {
        // Loop the second half; length a whole number of (sub-octave) periods.
        const double period = 48000.0 / (440.0 * std::pow(2.0, (note - 69) / 12.0)) * 2.0;
        const double want = len * 0.45;
        const double periods = std::floor(want / period);
        const uint32_t loopLen = static_cast<uint32_t>(std::lround(periods * period));
        le = len - 64;
        ls = le - loopLen + 1;
        crossfadeLoop(x, static_cast<uint32_t>(ls), static_cast<uint32_t>(le),
                      std::min<uint32_t>(4800, loopLen / 2));
      }

      char name[64];
      std::snprintf(name, sizeof name, "%s-%03d.wav", pk.id, note);
      writeWav16(dir + "/samples/" + name, x.data(), static_cast<uint32_t>(x.size()), 48000, ls, le);
      bytes += x.size() * 2 + 44;

      const int lokey = note == pk.lo ? 0 : note - pk.step / 2;
      const int hikey = note + pk.step >= pk.hi + 1 ? 127 : note + (pk.step - 1) / 2;
      char line[256];
      std::snprintf(line, sizeof line, "<region> sample=%s lokey=%d hikey=%d pitch_keycenter=%d%s\n", name,
                    lokey, hikey, note, pk.loop ? " loop_mode=loop_continuous" : "");
      sfz += line;
    }
    FILE *f = std::fopen((dir + "/" + pk.id + ".sfz").c_str(), "w");
    std::fputs(sfz.c_str(), f);
    std::fclose(f);
    std::printf("%-16s %3zu KB\n", pk.id, bytes / 1024);
  }
  return 0;
}
