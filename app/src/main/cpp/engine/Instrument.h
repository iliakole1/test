#pragma once

#include <atomic>
#include <cstdint>
#include <vector>

#include "ParamInfo.h"

namespace fk {

/*
 * Everything the app can play implements this. Threading contract:
 *
 *   - noteOn / noteOff / setParam / setExpression / setBend / process run on
 *     the audio thread only (Synth delivers them from its event queue).
 *   - name / family / params / presets / paramValue are safe from any thread.
 *
 * process() writes `frames` mono samples (it does not add). 48 kHz fixed: the
 * nts1 engines are built around it, and the audio stream asks for it.
 */
class Instrument {
 public:
  virtual ~Instrument() = default;

  virtual const char *name() const = 0;
  /* "FM", "Synth", "Keys", "Rompler", "Sampler" — groups the picker. */
  virtual const char *family() const = 0;

  virtual int paramCount() const = 0;
  virtual const ParamInfo &param(int index) const = 0;

  /* Which parameter, if any, selects a preset; -1 when there is none. */
  virtual int presetParam() const { return -1; }
  virtual int presetCount() const { return 0; }
  virtual const char *presetName(int) const { return ""; }

  /* Last value applied, readable from the UI thread. */
  int32_t paramValue(int index) const {
    return index >= 0 && index < static_cast<int>(values_.size())
               ? values_[index].load(std::memory_order_relaxed)
               : 0;
  }

  virtual void setParam(int index, int32_t value) = 0;
  virtual void noteOn(uint8_t note, uint8_t velocity) = 0;
  virtual void noteOff(uint8_t note) = 0;
  virtual void allNotesOff() = 0;
  /* Pitch bend in semitones, applied to every voice. */
  virtual void setBend(float semitones) = 0;
  /* Continuous timbre control from the keyboard, -1..1. Optional. */
  virtual void setExpression(float) {}
  virtual void process(float *out, uint32_t frames) = 0;
  virtual int activeVoices() const = 0;

 protected:
  void initValues(int count) {
    values_ = std::vector<std::atomic<int32_t>>(static_cast<size_t>(count));
    for (auto &v : values_) v.store(0, std::memory_order_relaxed);
  }
  void storeValue(int index, int32_t v) {
    if (index >= 0 && index < static_cast<int>(values_.size()))
      values_[index].store(v, std::memory_order_relaxed);
  }

 private:
  std::vector<std::atomic<int32_t>> values_;
};

}  // namespace fk
