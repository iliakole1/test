#include "Sfz.h"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <map>
#include <unordered_map>

namespace fk {
namespace {

using Opcodes = std::map<std::string, std::string>;

std::string stripComments(const std::string &in) {
  std::string out;
  out.reserve(in.size());
  for (size_t i = 0; i < in.size(); ++i) {
    if (in[i] == '/' && i + 1 < in.size() && in[i + 1] == '/') {
      while (i < in.size() && in[i] != '\n') ++i;
      out.push_back('\n');
    } else if (in[i] == '/' && i + 1 < in.size() && in[i + 1] == '*') {
      i += 2;
      while (i + 1 < in.size() && !(in[i] == '*' && in[i + 1] == '/')) ++i;
      ++i;
    } else {
      out.push_back(in[i]);
    }
  }
  return out;
}

bool isNameChar(char c) { return std::isalnum(static_cast<unsigned char>(c)) || c == '_'; }

/* True if an opcode name followed by '=' starts at i. */
bool opcodeAt(const std::string &s, size_t i) {
  size_t j = i;
  while (j < s.size() && isNameChar(s[j])) ++j;
  return j > i && j < s.size() && s[j] == '=';
}

std::string trim(const std::string &s) {
  size_t a = 0, b = s.size();
  while (a < b && std::isspace(static_cast<unsigned char>(s[a]))) ++a;
  while (b > a && std::isspace(static_cast<unsigned char>(s[b - 1]))) --b;
  return s.substr(a, b - a);
}

/* "60", "c4", "c#4", "db4" -> MIDI note. SFZ puts middle C (60) at c4. */
int parseNote(const std::string &v) {
  if (v.empty()) return -1;
  if (std::isdigit(static_cast<unsigned char>(v[0])) || v[0] == '-') return std::atoi(v.c_str());
  static const int kBase[] = {9, 11, 0, 2, 4, 5, 7};  // a b c d e f g
  const char l = static_cast<char>(std::tolower(static_cast<unsigned char>(v[0])));
  if (l < 'a' || l > 'g') return -1;
  int n = kBase[l - 'a'];
  size_t i = 1;
  if (i < v.size() && v[i] == '#') { ++n; ++i; }
  else if (i < v.size() && v[i] == 'b' && i + 1 < v.size()) { --n; ++i; }
  return n + (std::atoi(v.c_str() + i) + 1) * 12;
}

float num(const Opcodes &o, const char *k, float def) {
  auto it = o.find(k);
  return it == o.end() ? def : static_cast<float>(std::atof(it->second.c_str()));
}
int note(const Opcodes &o, const char *k, int def) {
  auto it = o.find(k);
  if (it == o.end()) return def;
  const int n = parseNote(it->second);
  return n < 0 ? def : n;
}
std::string str(const Opcodes &o, const char *k) {
  auto it = o.find(k);
  return it == o.end() ? std::string() : it->second;
}

std::string joinPath(const std::string &dir, std::string rel) {
  std::replace(rel.begin(), rel.end(), '\\', '/');
  if (!rel.empty() && rel[0] == '/') return rel;
  return dir + rel;
}

}  // namespace

std::unique_ptr<SamplerProgram> loadSfz(FileSource &files, const std::string &path, std::string *error) {
  std::vector<uint8_t> raw;
  if (!files.read(path, raw)) {
    if (error) *error = "cannot read " + path;
    return nullptr;
  }
  std::string text = stripComments(std::string(raw.begin(), raw.end()));

  // #define $NAME value  — plain textual substitution, applied up front.
  std::vector<std::pair<std::string, std::string>> defines;
  {
    std::string kept;
    size_t lineStart = 0;
    while (lineStart <= text.size()) {
      size_t lineEnd = text.find('\n', lineStart);
      if (lineEnd == std::string::npos) lineEnd = text.size();
      std::string line = text.substr(lineStart, lineEnd - lineStart);
      std::string t = trim(line);
      if (t.rfind("#define", 0) == 0) {
        std::string rest = trim(t.substr(7));
        size_t sp = rest.find_first_of(" \t");
        if (sp != std::string::npos) defines.emplace_back(rest.substr(0, sp), trim(rest.substr(sp)));
      } else if (t.rfind("#", 0) != 0) {
        kept += line;
        kept.push_back('\n');
      }
      lineStart = lineEnd + 1;
    }
    text = kept;
    for (auto &d : defines) {
      size_t p = 0;
      while ((p = text.find(d.first, p)) != std::string::npos) {
        text.replace(p, d.first.size(), d.second);
        p += d.second.size();
      }
    }
  }

  auto program = std::make_unique<SamplerProgram>();
  {
    std::string base = path.substr(path.find_last_of("/:") + 1);
    program->name = base.substr(0, base.rfind('.'));
  }
  const std::string sfzDir = parentDir(path);

  Opcodes control, global, group, region;
  enum Level { kNone, kControl, kGlobal, kGroup, kRegion } level = kNone;
  std::unordered_map<std::string, std::shared_ptr<const SampleBuffer>> cache;
  bool envTaken = false;

  auto flushRegion = [&]() {
    if (level != kRegion) return;
    Opcodes m = control;
    for (auto *src : {&global, &group, &region})
      for (auto &kv : *src) m[kv.first] = kv.second;
    region.clear();

    const std::string trig = str(m, "trigger");
    if (!trig.empty() && trig != "attack") return;  // release triggers: not yet
    const std::string sampleRel = str(m, "sample");
    if (sampleRel.empty() || sampleRel[0] == '*') return;  // *sine etc: generators not supported

    const std::string samplePath = joinPath(sfzDir, str(m, "default_path") + sampleRel);
    std::shared_ptr<const SampleBuffer> buf;
    auto hit = cache.find(samplePath);
    if (hit != cache.end()) {
      buf = hit->second;
    } else {
      std::vector<uint8_t> bytes;
      auto sb = std::make_shared<SampleBuffer>();
      std::string err;
      if (!files.read(samplePath, bytes) || !decodeAudio(bytes, *sb, &err)) {
        if (error) *error = "skipped " + samplePath + (err.empty() ? "" : ": " + err);
        cache[samplePath] = nullptr;
        return;
      }
      sb->name = sampleRel;
      buf = sb;
      cache[samplePath] = buf;
    }
    if (!buf) return;

    Zone z;
    z.sample = buf;
    const int key = note(m, "key", -1);
    z.loKey = static_cast<uint8_t>(std::clamp(note(m, "lokey", key >= 0 ? key : 0), 0, 127));
    z.hiKey = static_cast<uint8_t>(std::clamp(note(m, "hikey", key >= 0 ? key : 127), 0, 127));
    z.rootKey = static_cast<uint8_t>(std::clamp(note(m, "pitch_keycenter", key >= 0 ? key : 60), 0, 127));
    z.loVel = static_cast<uint8_t>(std::clamp(static_cast<int>(num(m, "lovel", 1)), 1, 127));
    z.hiVel = static_cast<uint8_t>(std::clamp(static_cast<int>(num(m, "hivel", 127)), 1, 127));
    z.tuneCents = num(m, "tune", 0.f) + 100.f * num(m, "transpose", 0.f);
    z.gain = std::pow(10.f, num(m, "volume", 0.f) / 20.f);
    const uint32_t frames = buf->frames();
    z.offset = std::min<uint32_t>(static_cast<uint32_t>(num(m, "offset", 0)), frames ? frames - 1 : 0);
    z.end = std::min<uint32_t>(static_cast<uint32_t>(num(m, "end", 0)), frames);

    const std::string lm = str(m, "loop_mode").empty() ? str(m, "loopmode") : str(m, "loop_mode");
    const bool fileLoop = buf->loopStart >= 0;
    if (lm == "one_shot") z.loopMode = LoopMode::kOneShot;
    else if (lm == "loop_continuous") z.loopMode = LoopMode::kLoopContinuous;
    else if (lm == "loop_sustain") z.loopMode = LoopMode::kLoopSustain;
    else if (lm == "no_loop") z.loopMode = LoopMode::kNoLoop;
    else z.loopMode = fileLoop ? LoopMode::kLoopContinuous : LoopMode::kNoLoop;

    float ls = num(m, "loop_start", num(m, "loopstart", fileLoop ? static_cast<float>(buf->loopStart) : 0.f));
    float le = num(m, "loop_end", num(m, "loopend", fileLoop ? static_cast<float>(buf->loopEnd) : frames - 1.f));
    z.loopStart = static_cast<uint32_t>(std::clamp(ls, 0.f, frames ? frames - 1.f : 0.f));
    z.loopEnd = static_cast<uint32_t>(std::clamp(le, 0.f, frames ? frames - 1.f : 0.f));
    if (z.loopEnd <= z.loopStart + 4) z.loopMode = z.loopMode == LoopMode::kOneShot ? LoopMode::kOneShot : LoopMode::kNoLoop;

    z.seqLength = static_cast<uint8_t>(std::clamp(static_cast<int>(num(m, "seq_length", 1)), 1, 16));
    z.seqPosition = static_cast<uint8_t>(std::clamp(static_cast<int>(num(m, "seq_position", 1)), 1, 16));

    if (!envTaken) {
      envTaken = true;
      program->env.attackMs = std::max(0.5f, num(m, "ampeg_attack", 0.002f) * 1000.f);
      program->env.decayMs = std::max(1.f, num(m, "ampeg_decay", 1.f) * 1000.f);
      program->env.sustain = std::clamp(num(m, "ampeg_sustain", 100.f) * 0.01f, 0.f, 1.f);
      program->env.releaseMs = std::max(1.f, num(m, "ampeg_release", 0.3f) * 1000.f);
    }
    program->zones.push_back(std::move(z));
  };

  size_t i = 0;
  while (i < text.size()) {
    const char c = text[i];
    if (std::isspace(static_cast<unsigned char>(c))) { ++i; continue; }
    if (c == '<') {
      const size_t close = text.find('>', i);
      if (close == std::string::npos) break;
      const std::string h = text.substr(i + 1, close - i - 1);
      flushRegion();
      if (h == "control") { level = kControl; control.clear(); }
      else if (h == "global") { level = kGlobal; global.clear(); group.clear(); }
      else if (h == "group" || h == "master") { level = kGroup; group.clear(); }
      else if (h == "region") { level = kRegion; region.clear(); }
      else level = kNone;  // <curve>, <effect>, <midi>: ignored
      i = close + 1;
      continue;
    }
    if (opcodeAt(text, i)) {
      size_t eq = text.find('=', i);
      std::string name = text.substr(i, eq - i);
      size_t v = eq + 1, e = v;
      // A value runs until the next opcode, header or end of line.
      while (e < text.size() && text[e] != '\n' && text[e] != '<') {
        if (std::isspace(static_cast<unsigned char>(text[e])) && opcodeAt(text, e + 1)) break;
        ++e;
      }
      std::string value = trim(text.substr(v, e - v));
      if (name != "sample" && name != "default_path") {
        size_t sp = value.find_first_of(" \t");
        if (sp != std::string::npos) value = value.substr(0, sp);
      }
      Opcodes *target = level == kControl ? &control : level == kGlobal ? &global
                        : level == kGroup ? &group : level == kRegion ? &region : nullptr;
      if (target) (*target)[name] = value;
      i = e;
      continue;
    }
    ++i;  // stray character
  }
  flushRegion();

  if (program->zones.empty()) {
    if (error && error->empty()) *error = "no playable regions in " + path;
    return nullptr;
  }
  return program;
}

std::unique_ptr<SamplerProgram> makeSingleSampleProgram(std::shared_ptr<const SampleBuffer> sample,
                                                        uint8_t rootKey) {
  auto p = std::make_unique<SamplerProgram>();
  p->name = sample->name;
  Zone z;
  z.rootKey = rootKey;
  if (sample->loopStart >= 0) {
    z.loopMode = LoopMode::kLoopSustain;
    z.loopStart = static_cast<uint32_t>(sample->loopStart);
    z.loopEnd = static_cast<uint32_t>(sample->loopEnd);
  } else {
    z.loopEnd = sample->frames() ? sample->frames() - 1 : 0;
  }
  z.sample = std::move(sample);
  p->zones.push_back(std::move(z));
  p->env = {2.f, 2000.f, 1.f, 250.f};
  return p;
}

}  // namespace fk
