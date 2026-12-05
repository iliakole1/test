#pragma once

/*
 * Chord recognition for the auto-accompaniment, the two ways Casio keyboards
 * did it:
 *
 *   Casio Chord  one finger plays a major chord. Add keys to the LEFT of it
 *                for more: 1 extra = minor, 2 = seventh, 3 = minor seventh.
 *                The rightmost key is always the root.
 *   Fingered     play the chord itself, any inversion. Recognises major,
 *                minor, 7, m7, maj7, dim, aug, sus4 and 6, with or without
 *                the fifth. One key alone still gives its major chord.
 */

#include <cstdint>
#include <string>
#include <vector>

namespace fk {

enum class ChordType : uint8_t { kMajor, kMinor, kSeventh, kMinor7, kMajor7, kDim, kAug, kSus4, kSixth, kCount };

struct Chord {
  int root = -1;  // pitch class 0..11, -1 = none
  ChordType type = ChordType::kMajor;
  bool valid() const { return root >= 0; }
  bool operator==(const Chord &o) const { return root == o.root && type == o.type; }
};

/* Semitones above the root, root included. */
const std::vector<int> &chordIntervals(ChordType t);
std::string chordName(const Chord &c);

/* `held` lists the MIDI notes currently down in the chord zone. No
 * allocation: these run on the audio thread. */
Chord casioChord(const int *held, int count);
Chord fingeredChord(const int *held, int count);

}  // namespace fk
