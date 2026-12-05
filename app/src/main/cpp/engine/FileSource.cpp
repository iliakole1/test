#include "FileSource.h"

#include <cstdio>

namespace fk {

std::string StdioFileSource::resolve(const std::string &path) const {
  if (path.rfind("asset:", 0) == 0) return assetRoot_ + "/" + path.substr(6);
  return path;
}

bool StdioFileSource::read(const std::string &path, std::vector<uint8_t> &out) {
  FILE *f = std::fopen(resolve(path).c_str(), "rb");
  if (!f) return false;
  std::fseek(f, 0, SEEK_END);
  const long size = std::ftell(f);
  std::fseek(f, 0, SEEK_SET);
  if (size < 0) {
    std::fclose(f);
    return false;
  }
  out.resize(static_cast<size_t>(size));
  const size_t got = size ? std::fread(out.data(), 1, out.size(), f) : 0;
  std::fclose(f);
  return got == out.size();
}

std::string parentDir(const std::string &path) {
  const size_t slash = path.find_last_of('/');
  if (slash != std::string::npos) return path.substr(0, slash + 1);
  if (path.rfind("asset:", 0) == 0) return "asset:";
  return "";
}

}  // namespace fk
