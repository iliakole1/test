#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace fk {

/*
 * Where sample data comes from. Paths starting with "asset:" are read from the
 * APK on Android; everything else is a filesystem path. The host build reads
 * "asset:" paths from app/src/main/assets so tests see the same files.
 */
class FileSource {
 public:
  virtual ~FileSource() = default;
  virtual bool read(const std::string &path, std::vector<uint8_t> &out) = 0;
};

class StdioFileSource : public FileSource {
 public:
  explicit StdioFileSource(std::string assetRoot = "") : assetRoot_(std::move(assetRoot)) {}
  bool read(const std::string &path, std::vector<uint8_t> &out) override;

 protected:
  std::string resolve(const std::string &path) const;
  std::string assetRoot_;
};

/* "a/b/c.sfz" -> "a/b/" (keeps any "asset:" prefix). */
std::string parentDir(const std::string &path);

}  // namespace fk
