#include "AudioEngine.h"

#include <android/log.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "FoldKeys", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "FoldKeys", __VA_ARGS__)

namespace fk {

bool AudioEngine::start() {
  std::lock_guard<std::mutex> g(lock_);
  wanted_ = true;
  return openLocked();
}

bool AudioEngine::openLocked() {
  oboe::AudioStreamBuilder b;
  b.setDirection(oboe::Direction::Output)
      ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
      ->setSharingMode(oboe::SharingMode::Exclusive)
      ->setFormat(oboe::AudioFormat::Float)
      ->setChannelCount(oboe::ChannelCount::Stereo)
      ->setSampleRate(48000)
      ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
      ->setUsage(oboe::Usage::Game)  // Game = lowest-latency route on Samsung; Media is the alternative
      ->setContentType(oboe::ContentType::Music)
      ->setDataCallback(this)
      ->setErrorCallback(this);

  oboe::Result r = b.openStream(stream_);
  if (r != oboe::Result::OK) {
    LOGE("openStream failed: %s", oboe::convertToText(r));
    return false;
  }
  // Two bursts of buffer is the usual sweet spot between latency and glitches.
  stream_->setBufferSizeInFrames(stream_->getFramesPerBurst() * 2);
  r = stream_->requestStart();
  if (r != oboe::Result::OK) {
    LOGE("requestStart failed: %s", oboe::convertToText(r));
    stream_->close();
    stream_.reset();
    return false;
  }
  LOGI("stream: %d Hz, burst %d, %s, %s", stream_->getSampleRate(), stream_->getFramesPerBurst(),
       stream_->getSharingMode() == oboe::SharingMode::Exclusive ? "exclusive" : "shared",
       oboe::convertToText(stream_->getAudioApi()));
  return true;
}

void AudioEngine::stop() {
  std::lock_guard<std::mutex> g(lock_);
  wanted_ = false;
  if (stream_) {
    stream_->stop();
    stream_->close();
    stream_.reset();
  }
}

double AudioEngine::latencyMs() {
  std::lock_guard<std::mutex> g(lock_);
  if (!stream_) return -1;
  auto l = stream_->calculateLatencyMillis();
  return l ? l.value() : -1;
}

int AudioEngine::framesPerBurst() {
  std::lock_guard<std::mutex> g(lock_);
  return stream_ ? stream_->getFramesPerBurst() : 0;
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream *, void *audioData,
                                                   int32_t numFrames) {
  synth_.render(static_cast<float *>(audioData), static_cast<uint32_t>(numFrames));
  return oboe::DataCallbackResult::Continue;
}

void AudioEngine::onErrorAfterClose(oboe::AudioStream *, oboe::Result error) {
  LOGI("stream closed (%s), reopening", oboe::convertToText(error));
  std::lock_guard<std::mutex> g(lock_);
  stream_.reset();
  if (wanted_) openLocked();
}

}  // namespace fk
