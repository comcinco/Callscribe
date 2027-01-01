// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

#include "engine.h"

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <memory>

#include "c-api.h"
#include "tinyasr.h"

namespace engine {
namespace {

constexpr int kRate = 16000;

class PcmReader {
 public:
  explicit PcmReader(const std::string &path) : f_(std::fopen(path.c_str(), "rb")) {
    if (!f_) throw std::runtime_error("no se puede abrir el audio");
    std::fseek(f_, 0, SEEK_END);
    total_ = std::ftell(f_) / 2;
    std::rewind(f_);
  }
  ~PcmReader() { std::fclose(f_); }
  PcmReader(const PcmReader &) = delete;
  PcmReader &operator=(const PcmReader &) = delete;

  bool next(std::vector<float> &out) {
    raw_.resize(kRate);  // 1 s
    size_t n = std::fread(raw_.data(), 2, raw_.size(), f_);
    out.resize(n);
    for (size_t i = 0; i < n; i++) out[i] = raw_[i] / 32768.0f;
    read_ += n;
    return n > 0;
  }
  float progress() const { return total_ > 0 ? float(double(read_) / double(total_)) : 1.0f; }

 private:
  FILE *f_;
  long total_ = 0;
  long read_ = 0;
  std::vector<int16_t> raw_;
};

template <typename T, void (*Free)(T *)>
struct Deleter {
  void operator()(T *p) const { Free(p); }
};

using VoicesPtr = std::unique_ptr<const SherpaOnnxOnlineSpeakerDiarization,
                                  Deleter<const SherpaOnnxOnlineSpeakerDiarization, SherpaOnnxDestroyOnlineSpeakerDiarization>>;
using TextPtr = std::unique_ptr<tinyasr_models, Deleter<tinyasr_models, tinyasr_free>>;

VoicesPtr load_voices(const std::string &model, int threads, int chunk_ms) {
  SherpaOnnxOnlineSpeakerDiarizationConfig cfg;
  std::memset(&cfg, 0, sizeof(cfg));
  cfg.model = model.c_str();
  cfg.chunk_size_ms = chunk_ms;
  cfg.num_threads = threads;
  cfg.provider = "cpu";
  VoicesPtr d(SherpaOnnxCreateOnlineSpeakerDiarization(&cfg));
  if (!d) throw std::runtime_error("no se pudo cargar el modelo de voces");
  return d;
}

TextPtr load_text(const std::string &asr, const std::string &vad) {
  char err[512] = {0};
  TextPtr m(tinyasr_load_file(asr.c_str(), vad.c_str(), err, sizeof err));
  if (!m) throw std::runtime_error(std::string("TinyASR: ") + err);
  return m;
}

}  // namespace

void check_text(const std::string &asr, const std::string &vad) { load_text(asr, vad); }
void check_voices(const std::string &model) { load_voices(model, 1, 27200); }

std::vector<uint8_t> diarize(const std::string &model, const std::string &pcm, int threads,
                             int chunk_ms, const Progress &progress) {
  VoicesPtr d = load_voices(model, threads, chunk_ms);
  std::unique_ptr<const SherpaOnnxOnlineStream,
                  Deleter<const SherpaOnnxOnlineStream, SherpaOnnxDestroyOnlineStream>>
      s(SherpaOnnxOnlineSpeakerDiarizationCreateStream(d.get()));
  if (!s) throw std::runtime_error("no se pudo iniciar el modelo de voces");

  std::vector<uint8_t> out;
  PcmReader in(pcm);
  auto drain = [&] {
    int32_t ready;
    while ((ready = SherpaOnnxOnlineSpeakerDiarizationIsReady(d.get(), s.get())) == 1) {
      SherpaOnnxOnlineSpeakerDiarizationResult r;
      std::memset(&r, 0, sizeof(r));
      if (!SherpaOnnxOnlineSpeakerDiarizationDecodeStream(d.get(), s.get()) ||
          !SherpaOnnxOnlineSpeakerDiarizationGetResult(d.get(), s.get(), &r) ||
          r.num_speaker_slots != 8) {
        throw std::runtime_error("falló la separación de voces");
      }
      if (r.num_frames > 0) out.insert(out.end(), r.speaker_activity, r.speaker_activity + r.num_frames);
      if (!progress(in.progress())) throw Cancelled();
    }
    if (ready != 0) throw std::runtime_error("falló la separación de voces");
  };
  std::vector<float> buf;
  while (in.next(buf)) {
    SherpaOnnxOnlineStreamAcceptWaveform(s.get(), kRate, buf.data(), int32_t(buf.size()));
    drain();
  }
  SherpaOnnxOnlineStreamInputFinished(s.get());
  drain();
  return out;
}

std::string transcribe(const std::string &asr, const std::string &vad, const std::string &pcm,
                       const std::string &lang, int threads, const Progress &progress) {
  char err[512] = {0};
  TextPtr m = load_text(asr, vad);
  tinyasr_set_threads(m.get(), uint32_t(std::max(1, threads)));
  std::unique_ptr<tinyasr_file, Deleter<tinyasr_file, tinyasr_file_free>> f(
      tinyasr_file_new(m.get(), lang.c_str(), 0, err, sizeof err));
  if (!f) throw std::runtime_error(std::string("TinyASR: ") + err);

  std::string out = "[";
  PcmReader in(pcm);
  auto drain = [&] {
    while (const char *piece = tinyasr_file_next(f.get())) {
      std::string p(piece);  // "[...]": se quitan los corchetes y se encadena
      size_t a = p.find('['), b = p.rfind(']');
      if (a != std::string::npos && b != std::string::npos && p.find('{') != std::string::npos) {
        if (out.size() > 1) out += ',';
        out.append(p, a + 1, b - a - 1);
      }
    }
    if (!progress(in.progress())) throw Cancelled();
  };
  std::vector<float> buf;
  while (in.next(buf)) {
    tinyasr_file_push(f.get(), buf.data(), buf.size());
    drain();
  }
  tinyasr_file_finish(f.get());
  drain();
  return out + "]";
}

}  // namespace engine
