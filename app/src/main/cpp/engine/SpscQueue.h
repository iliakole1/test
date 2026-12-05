#pragma once

#include <array>
#include <atomic>
#include <cstddef>

namespace fk {

/* Lock-free single-producer / single-consumer ring. N must be a power of two. */
template <typename T, size_t N>
class SpscQueue {
  static_assert((N & (N - 1)) == 0, "N must be a power of two");

 public:
  bool push(const T &v) {
    const size_t w = write_.load(std::memory_order_relaxed);
    if (w - read_.load(std::memory_order_acquire) >= N) return false;
    buf_[w & (N - 1)] = v;
    write_.store(w + 1, std::memory_order_release);
    return true;
  }

  bool pop(T &out) {
    const size_t r = read_.load(std::memory_order_relaxed);
    if (r == write_.load(std::memory_order_acquire)) return false;
    out = buf_[r & (N - 1)];
    read_.store(r + 1, std::memory_order_release);
    return true;
  }

 private:
  std::array<T, N> buf_{};
  alignas(64) std::atomic<size_t> write_{0};
  alignas(64) std::atomic<size_t> read_{0};
};

}  // namespace fk
