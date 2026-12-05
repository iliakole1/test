#pragma once

#include <memory>
#include <mutex>

#include <oboe/Oboe.h>

#include "Synth.h"

namespace fk {

/*
 * Oboe output stream feeding Synth::render. Asks for 48 kHz float stereo,
 * low-latency, exclusive; lets Oboe resample if the device insists on another
 * rate, because the engines are built for 48 kHz. Reopens itself when the
 * route changes (headphones in/out, USB/BT audio).
 */
class AudioEngine : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
 public:
  explicit AudioEngine(Synth &synth) : synth_(synth) {}
  ~AudioEngine() override { stop(); }

  bool start();
  void stop();
  /* Output latency estimate in ms, or -1 when unknown. */
  double latencyMs();
  int framesPerBurst();

  oboe::DataCallbackResult onAudioReady(oboe::AudioStream *stream, void *audioData,
                                        int32_t numFrames) override;
  void onErrorAfterClose(oboe::AudioStream *stream, oboe::Result error) override;

 private:
  bool openLocked();

  Synth &synth_;
  std::mutex lock_;
  std::shared_ptr<oboe::AudioStream> stream_;
  bool wanted_ = false;
};

}  // namespace fk
