#include "Chords.h"

#include <algorithm>

namespace fk {

const std::vector<int> &chordIntervals(ChordType t) {
  static const std::vector<int> k[] = {
      {0, 4, 7},      {0, 3, 7},  {0, 4, 7, 10}, {0, 3, 7, 10}, {0, 4, 7, 11},
      {0, 3, 6},      {0, 4, 8},  {0, 5, 7},     {0, 4, 7, 9},
  };
  return k[static_cast<int>(t)];
}

std::string chordName(const Chord &c) {
  if (!c.valid()) return "";
  static const char *kRoots[] = {"C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"};
  static const char *kSuffix[] = {"", "m", "7", "m7", "maj7", "dim", "aug", "sus4", "6"};
  return std::string(kRoots[c.root]) + kSuffix[static_cast<int>(c.type)];
}

Chord casioChord(const int *held, int count) {
  if (count <= 0) return {};
  const int top = *std::max_element(held, held + count);
  static const ChordType kByExtra[] = {ChordType::kMajor, ChordType::kMinor, ChordType::kSeventh,
                                       ChordType::kMinor7};
  const size_t extra = std::min<size_t>(static_cast<size_t>(count - 1), 3);
  return {((top % 12) + 12) % 12, kByExtra[extra]};
}

Chord fingeredChord(const int *held, int count) {
  if (count <= 0) return {};
  uint16_t mask = 0;
  for (int i = 0; i < count; ++i) mask |= static_cast<uint16_t>(1u << (((held[i] % 12) + 12) % 12));
  const int lowest = ((*std::min_element(held, held + count) % 12) + 12) % 12;
  if (__builtin_popcount(mask) == 1) return {lowest, ChordType::kMajor};

  // Exact matches first, then the same chords without their fifth. Among
  // equals, a root in the bass wins, so C-E-G-A reads as C6, not Am7.
  for (int pass = 0; pass < 2; ++pass) {
    Chord best;
    int bestScore = -1;
    for (int t = 0; t < static_cast<int>(ChordType::kCount); ++t) {
      for (int root = 0; root < 12; ++root) {
        if (!(mask & (1u << root))) continue;
        uint16_t want = 0;
        for (int iv : chordIntervals(static_cast<ChordType>(t))) {
          if (pass == 1 && iv == 7) continue;
          want |= static_cast<uint16_t>(1u << ((root + iv) % 12));
        }
        if (want != mask) continue;
        const int score = (root == lowest ? 100 : 0) - t;  // simpler chord types first
        if (score > bestScore) {
          bestScore = score;
          best = {root, static_cast<ChordType>(t)};
        }
      }
    }
    if (best.valid()) return best;
  }
  return {lowest, ChordType::kMajor};  // unknown cluster: keep playing in the bass key
}

}  // namespace fk
