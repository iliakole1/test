/*
 * The instrument catalogue. Every nts1 oscillator unit, plus the sample engine.
 * Order here is the order in the picker.
 */
#include "Instruments.h"

#include "LogueInstrument.h"
#include "SamplerInstrument.h"
#include "logue_params.gen.h"

// Vendored, unmodified, from nts1-mkii-lab (see third_party/nts1/UPSTREAM_COMMIT).
#include "units/osc/casio/pt20.h"
#include "units/osc/cz/dsp.h"
#include "units/osc/dx/dsp.h"
#include "units/osc/epiano/dsp.h"
#include "units/osc/flute/dsp.h"
#include "units/osc/organ/dsp.h"
#include "units/osc/piano/dsp.h"
#include "units/osc/pluck/dsp.h"
#include "units/osc/poly8/dsp.h"
#include "units/osc/wt/dsp.h"

namespace fk {
namespace {

template <typename E>
void plainInit(E &e, std::vector<uint8_t> &) { e.init(); }

void pluckInit(PluckEngine &e, std::vector<uint8_t> &scratch) {
  scratch.assign(PluckEngine::kBufferSize * sizeof(float), 0);
  e.init(reinterpret_cast<float *>(scratch.data()));
}

void wtInit(WtEngine &e, std::vector<uint8_t> &scratch) {
  scratch.assign(WtEngine::kBufferSize, 0);
  auto *table = reinterpret_cast<int8_t *>(scratch.data());
  WtEngine::buildTable(table);
  e.init(table);
}

void casioInit(Pt20Engine &e, std::vector<uint8_t> &) { e.init(Pt20Engine::kPiano); }

std::vector<std::string> names(const char *(*fn)(int), int n) {
  std::vector<std::string> v;
  for (int i = 0; i < n; ++i) v.emplace_back(fn(i));
  return v;
}

/*
 * The PT-20 tones are seven separate units on the hardware (one slot each).
 * Here they are one instrument with the tone as a preset, appended after the
 * hardware parameters so the engine's ParamId order is untouched.
 */
constexpr int kCasioToneParam = sizeof(gen::kCasioParams) / sizeof(ParamInfo);
const ParamInfo kCasioParamsWithTone[] = {
    gen::kCasioParams[0], gen::kCasioParams[1], gen::kCasioParams[2], gen::kCasioParams[3],
    gen::kCasioParams[4], gen::kCasioParams[5], gen::kCasioParams[6], gen::kCasioParams[7],
    gen::kCasioParams[8], {"PRST", "Preset", 0, Pt20Engine::kNumTones - 1, 0, "strings"},
};
static_assert(kCasioToneParam == 9, "PT-20 header changed: update kCasioParamsWithTone");

class CasioInstrument : public LogueInstrument<Pt20Engine> {
 public:
  CasioInstrument()
      : LogueInstrument("PT-20", "Keys", kCasioParamsWithTone,
                        names(&Pt20Engine::toneName, Pt20Engine::kNumTones), &casioInit) {}

 protected:
  void applyParam(int index, int32_t value) override {
    if (index != kCasioToneParam) {
      LogueInstrument::applyParam(index, value);
      return;
    }
    value = std::clamp(value, 0, Pt20Engine::kNumTones - 1);
    storeValue(index, value);
    engine_->init(value);  // a tone change is a re-init on this engine
    for (int i = 0; i < kCasioToneParam; ++i) engine_->setParam(static_cast<uint8_t>(i), paramValue(i));
  }
};

}  // namespace

int instrumentCount() { return 12; }

/* One instance of instrument `index`, in catalogue order. Used for the live
 * instruments and for the sequencer's parts (a snapshot of a voice). */
std::unique_ptr<Instrument> makeInstrument(int index) {
  switch (index) {
    case 0: return std::make_unique<LogueInstrument<DxEngine>>(
        "FM6", "FM", gen::kDxParams, names(&DxEngine::presetName, DxEngine::kNumPresets), &plainInit<DxEngine>);
    case 1: return std::make_unique<LogueInstrument<CzEngine>>(
        "PD8", "FM", gen::kCzParams, names(&CzEngine::presetName, CzEngine::kNumPresets), &plainInit<CzEngine>);
    case 2: return std::make_unique<LogueInstrument<EPianoEngine>>(
        "E-Piano", "Keys", gen::kEpianoParams,
        std::vector<std::string>{"Rhodes", "Wurli", "Dyno", "Bark"}, &plainInit<EPianoEngine>);
    case 3: return std::make_unique<LogueInstrument<PianoEngine>>(
        "Piano", "Keys", gen::kPianoParams,
        std::vector<std::string>{"Grand", "Bright", "Mellow", "Honky", "Toy"}, &plainInit<PianoEngine>);
    case 4: return std::make_unique<LogueInstrument<OrganEngine>>(
        "Organ", "Keys", gen::kOrganParams,
        std::vector<std::string>{"Jazz", "Rock", "Vox", "Farfisa", "Pipe", "Theatre"}, &plainInit<OrganEngine>);
    case 5: return std::make_unique<CasioInstrument>();
    case 6: return std::make_unique<LogueInstrument<PolyEngine>>(
        "Poly8", "Synth", gen::kPoly8Params, std::vector<std::string>{}, &plainInit<PolyEngine>);
    case 7: return std::make_unique<LogueInstrument<WtEngine>>(
        "Wave", "Synth", gen::kWtParams, std::vector<std::string>{}, &wtInit);
    case 8: return std::make_unique<LogueInstrument<PluckEngine>>(
        "Pluck", "Physical", gen::kPluckParams,
        std::vector<std::string>{"Banjo", "Guitar", "Ukulele", "Mandolin", "Harp", "Koto"}, &pluckInit);
    case 9: return std::make_unique<LogueInstrument<FluteEngine>>(
        "Flute", "Physical", gen::kFluteParams,
        std::vector<std::string>{"Flute", "Ocarina", "Pan flute", "Recorder", "Piccolo"}, &plainInit<FluteEngine>);
    case 10: return std::make_unique<SamplerInstrument>(SamplerInstrument::Mode::kRompler);
    case 11: return std::make_unique<SamplerInstrument>(SamplerInstrument::Mode::kSampler);
    default: return nullptr;
  }
}

std::vector<std::unique_ptr<Instrument>> makeInstruments() {
  std::vector<std::unique_ptr<Instrument>> v;
  for (int i = 0; i < instrumentCount(); ++i) v.push_back(makeInstrument(i));
  return v;
}

}  // namespace fk
