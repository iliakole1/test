/*
 * JNI surface for com.iliakole.foldkeys.audio.NativeEngine. Kept thin on
 * purpose: everything interesting lives in engine/ where the host tests see it.
 */
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <jni.h>

#include <memory>
#include <string>

#include "AudioEngine.h"
#include "FileSource.h"
#include "Synth.h"

namespace {

/* "asset:" paths come out of the APK, anything else off the filesystem. */
class AssetFileSource : public fk::StdioFileSource {
 public:
  explicit AssetFileSource(AAssetManager *mgr) : mgr_(mgr) {}
  bool read(const std::string &path, std::vector<uint8_t> &out) override {
    if (path.rfind("asset:", 0) != 0) return StdioFileSource::read(path, out);
    AAsset *a = AAssetManager_open(mgr_, path.c_str() + 6, AASSET_MODE_BUFFER);
    if (!a) return false;
    const off_t len = AAsset_getLength(a);
    out.resize(static_cast<size_t>(len));
    const int got = AAsset_read(a, out.data(), static_cast<size_t>(len));
    AAsset_close(a);
    return got == len;
  }

 private:
  AAssetManager *mgr_;
};

struct Native {
  jobject assetRef = nullptr;  // keeps the Java AssetManager alive
  std::unique_ptr<fk::Synth> synth;
  std::unique_ptr<fk::AudioEngine> audio;
};

Native *N(jlong h) { return reinterpret_cast<Native *>(h); }

std::string str(JNIEnv *env, jstring s) {
  const char *c = env->GetStringUTFChars(s, nullptr);
  std::string out(c);
  env->ReleaseStringUTFChars(s, c);
  return out;
}

jstring paramString(JNIEnv *env, const fk::ParamInfo &p) {
  // id|label|min|max|init|type  — parsed by NativeEngine.kt
  std::string s = std::string(p.id) + "|" + p.label + "|" + std::to_string(p.min) + "|" +
                  std::to_string(p.max) + "|" + std::to_string(p.init) + "|" + p.type;
  return env->NewStringUTF(s.c_str());
}

}  // namespace

#define FK_JNI(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_iliakole_foldkeys_audio_NativeEngine_##name

FK_JNI(jlong, nativeCreate)(JNIEnv *env, jobject, jobject assetManager) {
  auto *n = new Native();
  n->assetRef = env->NewGlobalRef(assetManager);
  AAssetManager *mgr = AAssetManager_fromJava(env, n->assetRef);
  n->synth = std::make_unique<fk::Synth>(std::make_unique<AssetFileSource>(mgr));
  n->audio = std::make_unique<fk::AudioEngine>(*n->synth);
  return reinterpret_cast<jlong>(n);
}

FK_JNI(void, nativeDestroy)(JNIEnv *env, jobject, jlong h) {
  Native *n = N(h);
  n->audio.reset();  // stop audio before the synth goes away
  n->synth.reset();
  env->DeleteGlobalRef(n->assetRef);
  delete n;
}

FK_JNI(jboolean, nativeStart)(JNIEnv *, jobject, jlong h) { return N(h)->audio->start(); }
FK_JNI(void, nativeStop)(JNIEnv *, jobject, jlong h) { N(h)->audio->stop(); }
FK_JNI(jdouble, nativeLatencyMs)(JNIEnv *, jobject, jlong h) { return N(h)->audio->latencyMs(); }

FK_JNI(jint, nativeInstrumentCount)(JNIEnv *, jobject, jlong h) { return N(h)->synth->instrumentCount(); }
FK_JNI(jstring, nativeInstrumentName)(JNIEnv *env, jobject, jlong h, jint i) {
  return env->NewStringUTF(N(h)->synth->instrument(i).name());
}
FK_JNI(jstring, nativeInstrumentFamily)(JNIEnv *env, jobject, jlong h, jint i) {
  return env->NewStringUTF(N(h)->synth->instrument(i).family());
}
FK_JNI(jint, nativeParamCount)(JNIEnv *, jobject, jlong h, jint i) {
  return N(h)->synth->instrument(i).paramCount();
}
FK_JNI(jstring, nativeParamInfo)(JNIEnv *env, jobject, jlong h, jint i, jint p) {
  return paramString(env, N(h)->synth->instrument(i).param(p));
}
FK_JNI(jint, nativeParamValue)(JNIEnv *, jobject, jlong h, jint i, jint p) {
  return N(h)->synth->instrument(i).paramValue(p);
}
FK_JNI(jint, nativePresetParam)(JNIEnv *, jobject, jlong h, jint i) {
  return N(h)->synth->instrument(i).presetParam();
}
FK_JNI(jobjectArray, nativePresetNames)(JNIEnv *env, jobject, jlong h, jint i) {
  const fk::Instrument &inst = N(h)->synth->instrument(i);
  jobjectArray arr = env->NewObjectArray(inst.presetCount(), env->FindClass("java/lang/String"), nullptr);
  for (int k = 0; k < inst.presetCount(); ++k) {
    jstring s = env->NewStringUTF(inst.presetName(k));
    env->SetObjectArrayElement(arr, k, s);
    env->DeleteLocalRef(s);
  }
  return arr;
}
FK_JNI(jint, nativeRomplerIndex)(JNIEnv *, jobject, jlong h) { return N(h)->synth->romplerIndex(); }
FK_JNI(jint, nativeSamplerIndex)(JNIEnv *, jobject, jlong h) { return N(h)->synth->samplerIndex(); }

FK_JNI(jint, nativeFxParamCount)(JNIEnv *, jobject, jlong h) { return N(h)->synth->fxParamCount(); }
FK_JNI(jstring, nativeFxParamInfo)(JNIEnv *env, jobject, jlong h, jint p) {
  return paramString(env, N(h)->synth->fxParam(p));
}
FK_JNI(jint, nativeFxParamValue)(JNIEnv *, jobject, jlong h, jint p) { return N(h)->synth->fxParamValue(p); }
FK_JNI(void, nativeSetFxParam)(JNIEnv *, jobject, jlong h, jint p, jint v) { N(h)->synth->setFxParam(p, v); }

FK_JNI(void, nativeSelectInstrument)(JNIEnv *, jobject, jlong h, jint i) { N(h)->synth->selectInstrument(i); }
FK_JNI(void, nativeSetParam)(JNIEnv *, jobject, jlong h, jint i, jint p, jint v) {
  N(h)->synth->setParam(i, p, v);
}
FK_JNI(void, nativeNoteOn)(JNIEnv *, jobject, jlong h, jint note, jint vel) {
  N(h)->synth->noteOn(static_cast<uint8_t>(note), static_cast<uint8_t>(vel));
}
FK_JNI(void, nativeNoteOff)(JNIEnv *, jobject, jlong h, jint note) {
  N(h)->synth->noteOff(static_cast<uint8_t>(note));
}
FK_JNI(void, nativeAllNotesOff)(JNIEnv *, jobject, jlong h) { N(h)->synth->allNotesOff(); }
FK_JNI(void, nativeSetExpression)(JNIEnv *, jobject, jlong h, jfloat x) { N(h)->synth->setExpression(x); }
FK_JNI(void, nativeSetBend)(JNIEnv *, jobject, jlong h, jfloat s) { N(h)->synth->setBend(s); }
FK_JNI(void, nativeSetMasterGain)(JNIEnv *, jobject, jlong h, jfloat g) { N(h)->synth->setMasterGain(g); }
FK_JNI(jint, nativeActiveVoices)(JNIEnv *, jobject, jlong h) { return N(h)->synth->activeVoices(); }

// ---- rhythm section ----------------------------------------------------------
FK_JNI(jint, nativeRhythmParamCount)(JNIEnv *, jobject, jlong) { return fk::Rhythm::paramCount(); }
FK_JNI(jstring, nativeRhythmParamInfo)(JNIEnv *env, jobject, jlong, jint p) {
  return paramString(env, fk::Rhythm::param(p));
}
FK_JNI(jint, nativeRhythmParamValue)(JNIEnv *, jobject, jlong h, jint p) { return N(h)->synth->rhythm().value(p); }
FK_JNI(jobjectArray, nativeRhythmOptions)(JNIEnv *env, jobject, jlong, jint p) {
  const auto opts = fk::Rhythm::options(p);
  jobjectArray arr = env->NewObjectArray(static_cast<jsize>(opts.size()), env->FindClass("java/lang/String"), nullptr);
  for (size_t k = 0; k < opts.size(); ++k) {
    jstring s = env->NewStringUTF(opts[k].c_str());
    env->SetObjectArrayElement(arr, static_cast<jsize>(k), s);
    env->DeleteLocalRef(s);
  }
  return arr;
}
FK_JNI(void, nativeSetRhythmParam)(JNIEnv *, jobject, jlong h, jint p, jint v) { N(h)->synth->setRhythmParam(p, v); }
FK_JNI(void, nativeRhythmCommand)(JNIEnv *, jobject, jlong h, jint c) { N(h)->synth->rhythmCommand(c); }
/* [playing, armed, step, stepsPerBar, stepsPerBeat] */
FK_JNI(jintArray, nativeRhythmState)(JNIEnv *env, jobject, jlong h) {
  const fk::Rhythm &r = N(h)->synth->rhythm();
  const jint v[5] = {r.playing() ? 1 : 0, r.armed() ? 1 : 0, r.stepIndex(), r.stepsPerBar(), r.stepsPerBeat()};
  jintArray arr = env->NewIntArray(5);
  env->SetIntArrayRegion(arr, 0, 5, v);
  return arr;
}
FK_JNI(jstring, nativeChordName)(JNIEnv *env, jobject, jlong h) {
  return env->NewStringUTF(fk::chordName(N(h)->synth->rhythm().chord()).c_str());
}

// ---- sequencer ---------------------------------------------------------------
FK_JNI(void, nativeSeqCommand)(JNIEnv *, jobject, jlong h, jint cmd, jint value) { N(h)->synth->seqCommand(cmd, value); }
FK_JNI(void, nativeSeqAddNote)(JNIEnv *, jobject, jlong h, jint start, jint note, jint len, jint vel) {
  N(h)->synth->seqAddNote(start, note, len, vel);
}
FK_JNI(void, nativeSeqRemoveNote)(JNIEnv *, jobject, jlong h, jint start, jint note) { N(h)->synth->seqRemoveNote(start, note); }
/* [playing, recording, pending, countIn, pattern, bars, quantize, beatsPerBar, position,
 *  patternTicks, filled0..3, version, canUndo] then [start, length, note, velocity, part] per note. */
FK_JNI(jint, nativeCapturePart)(JNIEnv *, jobject, jlong h) { return N(h)->synth->capturePart(); }
FK_JNI(jintArray, nativeSeqState)(JNIEnv *env, jobject, jlong h) {
  std::vector<fk::SeqNote> notes;
  fk::SeqInfo i;
  N(h)->synth->seqSnapshot(notes, i);
  std::vector<jint> v = {i.playing, i.recording, i.pending, i.countIn, i.pattern, i.bars, i.quantize, i.beatsPerBar,
                         i.position, i.patternTicks, i.filled[0], i.filled[1], i.filled[2], i.filled[3], i.version, i.canUndo};
  for (const auto &n : notes) {
    v.push_back(n.start);
    v.push_back(n.length);
    v.push_back(n.note);
    v.push_back(n.velocity);
    v.push_back(n.part);
  }
  jintArray arr = env->NewIntArray(static_cast<jsize>(v.size()));
  env->SetIntArrayRegion(arr, 0, static_cast<jsize>(v.size()), v.data());
  return arr;
}

FK_JNI(jstring, nativeLoadRomplerProgram)(JNIEnv *env, jobject, jlong h, jstring path) {
  std::string err;
  const bool ok = N(h)->synth->loadRomplerProgram(str(env, path), &err);
  return ok ? nullptr : env->NewStringUTF(err.c_str());
}
FK_JNI(jstring, nativeLoadUserSample)(JNIEnv *env, jobject, jlong h, jstring path, jint root) {
  std::string err;
  const bool ok = N(h)->synth->loadUserSample(str(env, path), static_cast<uint8_t>(root), &err);
  return ok ? nullptr : env->NewStringUTF(err.c_str());
}
FK_JNI(void, nativeCollectGarbage)(JNIEnv *, jobject, jlong h) { N(h)->synth->collectGarbage(); }
