#pragma once

#include <memory>
#include <vector>

#include "Instrument.h"

namespace fk {

std::vector<std::unique_ptr<Instrument>> makeInstruments();

}  // namespace fk
