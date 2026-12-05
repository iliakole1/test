#pragma once

/*
 * Wraps any oscillator engine from nts1-mkii-lab (units/osc/<name>/dsp.h) as
 * an Instrument. Those engines were written portable on purpose — no logue SDK
 * includes, fixed 48 kHz, mono out, note callbacks with their own voice pool —
 * so the same code that runs on the NTS-1 mkII runs here unchanged.
 *
 * To add another unit: vendor its dsp.h + header.c, add it to
 * scripts/gen_logue_params.py, and add one line to Instruments.cpp.
 */

#include <algorithm>
#include <memory>
#include <string>
#include <type_traits>
#include <utility>
#include <vector>

#include "Instrument.h"

namespace fk {

namespace detail {
template <typename E, typename = void>
struct HasToneMod : std::false_type {};
template <typename E>
struct HasToneMod<E, std::void_t<decltype(std::declval<E &>().setToneMod(0.f))>>
    : std::true_type {};

template <typename E, typename = void>
struct HasShapeMod : std::false_type {};
template <typename E>
struct HasShapeMod<E, std::void_t<decltype(std::declval<E &>().setShapeMod(0.f))>>
    : std::true_type {};
}  // namespace detail

template <typename Engine>
class LogueInstrument : public Instrument {
 public:
  using InitFn = void (*)(Engine &, std::vector<uint8_t> &scratch);

  template <size_t N>
  LogueInstrument(const char *name, const char *family, const ParamInfo (&params)[N],
                  std::vector<std::string> presets, InitFn init)
      : name_(name), family_(family), params_(params), paramCount_(static_cast<int>(N)),
        presets_(std::move(presets)), init_(init) {
    engine_ = std::make_unique<Engine>();
    init_(*engine_, scratch_);
    initValues(paramCount_);
    for (int i = 0; i < paramCount_; ++i) {
      if (std::string(params_[i].id) == "PRST") presetParam_ = i;
      applyParam(i, params_[i].init);
    }
  }

  const char *name() const override { return name_; }
  const char *family() const override { return family_; }
  int paramCount() const override { return paramCount_; }
  const ParamInfo &param(int i) const override { return params_[i]; }
  int presetParam() const override { return presetParam_; }
  int presetCount() const override { return static_cast<int>(presets_.size()); }
  const char *presetName(int i) const override {
    return i >= 0 && i < presetCount() ? presets_[i].c_str() : "";
  }

  void setParam(int index, int32_t value) override {
    if (index < 0 || index >= paramCount_) return;
    applyParam(index, value);
  }

  void noteOn(uint8_t note, uint8_t velocity) override {
    engine_->noteOn(note, velocity == 0 ? 1 : velocity);
  }
  void noteOff(uint8_t note) override { engine_->noteOff(note); }
  void allNotesOff() override { engine_->allNoteOff(); }

  void setBend(float semitones) override {
    // The units read 14-bit bend as +/-2 semitones.
    const float b = std::clamp(8192.f + semitones * 4096.f, 0.f, 16383.f);
    engine_->setBend(static_cast<uint16_t>(b));
  }

  void setExpression(float x) override {
    if constexpr (detail::HasToneMod<Engine>::value) {
      engine_->setToneMod(x);
    } else if constexpr (detail::HasShapeMod<Engine>::value) {
      engine_->setShapeMod(x * 0.5f);
    }
  }

  void process(float *out, uint32_t frames) override { engine_->process(out, frames); }
  int activeVoices() const override { return engine_->activeVoices(); }

  Engine &engine() { return *engine_; }

 protected:
  virtual void applyParam(int index, int32_t value) {
    value = std::clamp(value, params_[index].min, params_[index].max);
    storeValue(index, value);
    engine_->setParam(static_cast<uint8_t>(index), value);
  }

  void reapplyAll() {
    for (int i = 0; i < paramCount_; ++i) engine_->setParam(static_cast<uint8_t>(i), paramValue(i));
  }

  std::unique_ptr<Engine> engine_;
  const char *name_;
  const char *family_;
  const ParamInfo *params_;
  int paramCount_;
  int presetParam_ = -1;
  std::vector<std::string> presets_;
  InitFn init_;
  std::vector<uint8_t> scratch_;  // delay lines / wavetables some engines need
};

}  // namespace fk
