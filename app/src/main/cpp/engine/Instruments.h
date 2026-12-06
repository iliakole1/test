#pragma once

#include <memory>
#include <vector>

#include "Instrument.h"

namespace fk {

std::vector<std::unique_ptr<Instrument>> makeInstruments();
std::unique_ptr<Instrument> makeInstrument(int index);
int instrumentCount();

}  // namespace fk
