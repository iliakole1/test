#pragma once

#include <memory>
#include <string>

#include "FileSource.h"
#include "SamplerProgram.h"

namespace fk {

/*
 * Loads the subset of SFZ v1 that a rompler foundation needs:
 *
 *   headers   <control> <global> <group> <region>   (inheritance in that order)
 *   opcodes   sample default_path lokey hikey key pitch_keycenter lovel hivel
 *             tune transpose volume amp_veltrack* offset end
 *             loop_mode loop_start loop_end (and loopstart/loopend)
 *             ampeg_attack ampeg_decay ampeg_sustain ampeg_release
 *             seq_length seq_position trigger(=attack only)
 *
 * Anything else is ignored rather than rejected, so most free libraries load
 * and simply lose the features we do not have yet. Samples shared between
 * regions are decoded once.
 *
 * (* parsed, not yet applied)
 */
std::unique_ptr<SamplerProgram> loadSfz(FileSource &files, const std::string &path,
                                        std::string *error = nullptr);

}  // namespace fk
