#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace fk {

/* Decoded audio, summed to mono. Loop points come from a `smpl` chunk if the
 * file has one, which is how most free multisample libraries ship them. */
struct SampleBuffer {
  std::vector<float> data;
  float sampleRate = 48000.f;
  int64_t loopStart = -1;  // -1: the file carries no loop
  int64_t loopEnd = -1;
  std::string name;
  uint32_t frames() const { return static_cast<uint32_t>(data.size()); }
};

/* PCM 8/16/24/32-bit integer and 32-bit float, any channel count. */
bool decodeWav(const std::vector<uint8_t> &bytes, SampleBuffer &out, std::string *error = nullptr);

/* WAV or Ogg Vorbis, picked by the file's magic bytes. */
bool decodeAudio(const std::vector<uint8_t> &bytes, SampleBuffer &out, std::string *error = nullptr);

/* 16-bit mono writer, used by the host tools to bake ROM packs. */
bool writeWav16(const std::string &path, const float *data, uint32_t frames, uint32_t sampleRate,
                int64_t loopStart = -1, int64_t loopEnd = -1);

}  // namespace fk
