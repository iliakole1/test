#include "Wav.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>

extern "C" int stb_vorbis_decode_memory(const unsigned char *mem, int len, int *channels, int *sample_rate,
                                        short **output);

namespace fk {
namespace {

uint32_t rd32(const uint8_t *p) { return p[0] | (p[1] << 8) | (p[2] << 16) | (uint32_t(p[3]) << 24); }
uint16_t rd16(const uint8_t *p) { return static_cast<uint16_t>(p[0] | (p[1] << 8)); }

void fail(std::string *e, const char *msg) {
  if (e) *e = msg;
}

}  // namespace

bool decodeWav(const std::vector<uint8_t> &b, SampleBuffer &out, std::string *error) {
  if (b.size() < 12 || std::memcmp(b.data(), "RIFF", 4) != 0 || std::memcmp(b.data() + 8, "WAVE", 4) != 0) {
    fail(error, "not a RIFF/WAVE file");
    return false;
  }
  uint16_t format = 0, channels = 0, bits = 0;
  uint32_t rate = 0;
  const uint8_t *pcm = nullptr;
  size_t pcmBytes = 0;
  int64_t loopStart = -1, loopEnd = -1;

  size_t pos = 12;
  while (pos + 8 <= b.size()) {
    const uint8_t *ck = b.data() + pos;
    const uint32_t size = rd32(ck + 4);
    const size_t bodyAt = pos + 8;
    const size_t avail = std::min<size_t>(size, b.size() - bodyAt);
    if (std::memcmp(ck, "fmt ", 4) == 0 && avail >= 16) {
      format = rd16(ck + 8);
      channels = rd16(ck + 10);
      rate = rd32(ck + 12);
      bits = rd16(ck + 22);
      if (format == 0xFFFE && avail >= 26) format = rd16(ck + 8 + 24);  // WAVE_FORMAT_EXTENSIBLE
    } else if (std::memcmp(ck, "data", 4) == 0) {
      pcm = ck + 8;
      pcmBytes = avail;
    } else if (std::memcmp(ck, "smpl", 4) == 0 && avail >= 36 + 24) {
      const uint32_t loops = rd32(ck + 8 + 28);
      if (loops > 0) {
        loopStart = rd32(ck + 8 + 36 + 8);
        loopEnd = rd32(ck + 8 + 36 + 12);  // inclusive in the spec
      }
    }
    pos = bodyAt + size + (size & 1);
  }

  if (!pcm || channels == 0 || rate == 0) {
    fail(error, "missing fmt or data chunk");
    return false;
  }
  const bool isFloat = format == 3;
  if (!(format == 1 || isFloat) || (isFloat && bits != 32) || (!isFloat && (bits < 8 || bits > 32 || bits % 8))) {
    fail(error, "unsupported sample format");
    return false;
  }

  const size_t bytesPer = bits / 8;
  const size_t frames = pcmBytes / (bytesPer * channels);
  out.data.assign(frames, 0.f);
  out.sampleRate = static_cast<float>(rate);
  const float chanScale = 1.f / channels;
  for (size_t f = 0; f < frames; ++f) {
    float acc = 0.f;
    for (size_t c = 0; c < channels; ++c) {
      const uint8_t *s = pcm + (f * channels + c) * bytesPer;
      float v;
      if (isFloat) {
        std::memcpy(&v, s, 4);
      } else if (bits == 8) {
        v = (s[0] - 128) / 128.f;
      } else if (bits == 16) {
        v = static_cast<int16_t>(rd16(s)) / 32768.f;
      } else if (bits == 24) {
        int32_t x = s[0] | (s[1] << 8) | (s[2] << 16);
        if (x & 0x800000) x |= ~0xFFFFFF;
        v = x / 8388608.f;
      } else {
        v = static_cast<int32_t>(rd32(s)) / 2147483648.f;
      }
      acc += v;
    }
    out.data[f] = acc * chanScale;
  }
  if (loopStart >= 0 && loopEnd > loopStart && loopEnd < static_cast<int64_t>(frames)) {
    out.loopStart = loopStart;
    out.loopEnd = loopEnd;
  }
  return true;
}

bool decodeAudio(const std::vector<uint8_t> &b, SampleBuffer &out, std::string *error) {
  if (b.size() >= 4 && std::memcmp(b.data(), "OggS", 4) == 0) {
    int channels = 0, rate = 0;
    short *pcm = nullptr;
    const int frames = stb_vorbis_decode_memory(b.data(), static_cast<int>(b.size()), &channels, &rate, &pcm);
    if (frames <= 0 || !pcm || channels <= 0) {
      if (pcm) std::free(pcm);
      fail(error, "could not decode Ogg Vorbis");
      return false;
    }
    out.data.assign(static_cast<size_t>(frames), 0.f);
    out.sampleRate = static_cast<float>(rate);
    const float scale = 1.f / (32768.f * channels);
    for (int f = 0; f < frames; ++f) {
      int acc = 0;
      for (int c = 0; c < channels; ++c) acc += pcm[f * channels + c];
      out.data[f] = acc * scale;
    }
    std::free(pcm);
    out.loopStart = out.loopEnd = -1;
    return true;
  }
  return decodeWav(b, out, error);
}

bool writeWav16(const std::string &path, const float *data, uint32_t frames, uint32_t rate,
                int64_t loopStart, int64_t loopEnd) {
  FILE *f = std::fopen(path.c_str(), "wb");
  if (!f) return false;
  const bool loop = loopStart >= 0 && loopEnd > loopStart;
  const uint32_t dataBytes = frames * 2;
  const uint32_t smplBytes = loop ? 36 + 24 : 0;
  auto w32 = [&](uint32_t v) { uint8_t b[4] = {uint8_t(v), uint8_t(v >> 8), uint8_t(v >> 16), uint8_t(v >> 24)}; std::fwrite(b, 1, 4, f); };
  auto w16 = [&](uint16_t v) { uint8_t b[2] = {uint8_t(v), uint8_t(v >> 8)}; std::fwrite(b, 1, 2, f); };
  std::fwrite("RIFF", 1, 4, f);
  w32(4 + 8 + 16 + 8 + dataBytes + (loop ? 8 + smplBytes : 0));
  std::fwrite("WAVEfmt ", 1, 8, f);
  w32(16); w16(1); w16(1); w32(rate); w32(rate * 2); w16(2); w16(16);
  if (loop) {
    std::fwrite("smpl", 1, 4, f);
    w32(smplBytes);
    w32(0); w32(0); w32(1000000000u / rate); w32(60); w32(0); w32(0); w32(0); w32(1); w32(0);
    w32(0); w32(0); w32(static_cast<uint32_t>(loopStart)); w32(static_cast<uint32_t>(loopEnd)); w32(0); w32(0);
  }
  std::fwrite("data", 1, 4, f);
  w32(dataBytes);
  for (uint32_t i = 0; i < frames; ++i) {
    const float v = std::clamp(data[i], -1.f, 1.f);
    w16(static_cast<uint16_t>(static_cast<int16_t>(std::lrintf(v * 32767.f))));
  }
  std::fclose(f);
  return true;
}

}  // namespace fk
