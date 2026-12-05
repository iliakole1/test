#pragma once

#include <cstdint>

namespace fk {

/*
 * One user-facing parameter. Values are integers in [min, max], exactly as the
 * nts1 units take them, so an engine ported from the hardware needs no
 * scaling layer. `type` is the logue unit type name ("percent", "msec",
 * "strings", ...) and only steers how the UI prints the number.
 */
struct ParamInfo {
  const char *id;
  const char *label;
  int32_t min;
  int32_t max;
  int32_t init;
  const char *type;
};

}  // namespace fk
