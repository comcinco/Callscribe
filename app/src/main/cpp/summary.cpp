// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

#include "summary.h"

#include <algorithm>
#include <memory>
#include <mutex>
#include <vector>

#include "engine.h"
#include "ggml-backend.h"
#include "llama.h"

#pragma clang diagnostic ignored "-Wdeprecated-declarations"
#pragma GCC diagnostic ignored "-Wdeprecated-declarations"

namespace engine {
namespace {

constexpr int kMaxTalk = 8000;  // tokens: unos 35 minutos de conversación
constexpr int kMaxAnswer = 60;
constexpr int kBatch = 256;

template <typename T, void (*Free)(T *)>
struct Deleter {
  void operator()(T *p) const { Free(p); }
};
using ModelPtr = std::unique_ptr<llama_model, Deleter<llama_model, llama_model_free>>;
using ContextPtr = std::unique_ptr<llama_context, Deleter<llama_context, llama_free>>;
using SamplerPtr = std::unique_ptr<llama_sampler, Deleter<llama_sampler, llama_sampler_free>>;

ModelPtr load(const std::string &path, const std::string &libs) {
  static std::once_flag once;
  std::call_once(once, [&] {
    llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
    if (!libs.empty()) ggml_backend_load_all_from_path(libs.c_str());
    llama_backend_init();
  });
  llama_model_params p = llama_model_default_params();
  p.n_gpu_layers = 0;
  ModelPtr m(llama_model_load_from_file(path.c_str(), p));
  if (!m) throw std::runtime_error("no se pudo cargar el modelo de resúmenes");
  return m;
}

std::vector<llama_token> tokens(const llama_vocab *v, const std::string &s, bool special) {
  std::vector<llama_token> t(s.size() + 8);
  int n = llama_tokenize(v, s.data(), int(s.size()), t.data(), int(t.size()), false, special);
  if (n < 0) throw std::runtime_error("no se pudo leer la conversación");
  t.resize(n);
  return t;
}

}  // namespace

void check_summary(const std::string &model, const std::string &libs) { load(model, libs); }

std::string summarize(const std::string &model, const std::string &libs, const std::string &before,
                      const std::string &talk, const std::string &after, int threads,
                      const std::function<bool(float)> &progress) {
  ModelPtr m = load(model, libs);
  const llama_vocab *v = llama_model_get_vocab(m.get());

  std::vector<llama_token> in = tokens(v, before, true);
  if (llama_vocab_get_add_bos(v)) in.insert(in.begin(), llama_vocab_bos(v));
  std::vector<llama_token> t = tokens(v, talk, false);  // lo dicho nunca se lee como instrucción especial
  if (int(t.size()) > kMaxTalk) {
    // De qué va una llamada se dice sobre todo al empezar y al acabar.
    const auto gap = tokens(v, "\n[...]\n", false);
    std::vector<llama_token> cut(t.begin(), t.begin() + kMaxTalk * 5 / 8);
    cut.insert(cut.end(), gap.begin(), gap.end());
    cut.insert(cut.end(), t.end() - kMaxTalk * 3 / 8, t.end());
    t.swap(cut);
  }
  in.insert(in.end(), t.begin(), t.end());
  t = tokens(v, after, true);
  in.insert(in.end(), t.begin(), t.end());

  llama_context_params cp = llama_context_default_params();
  cp.n_ctx = uint32_t(in.size()) + kMaxAnswer + 8;
  cp.n_batch = cp.n_ubatch = kBatch;
  cp.n_threads = cp.n_threads_batch = std::max(1, threads);
  ContextPtr ctx(llama_init_from_model(m.get(), cp));
  if (!ctx) throw std::runtime_error("no hay memoria para el resumen");

  auto feed = [&](llama_token *p, int n) {
    if (llama_decode(ctx.get(), llama_batch_get_one(p, n)) != 0) throw std::runtime_error("falló el resumen");
  };
  const float total = float(in.size() + kMaxAnswer);
  for (size_t i = 0; i < in.size(); i += kBatch) {
    if (!progress(float(i) / total)) throw Cancelled();
    feed(in.data() + i, int(std::min<size_t>(kBatch, in.size() - i)));
  }
  SamplerPtr pick(llama_sampler_init_greedy());
  std::string out;
  for (int k = 0; k < kMaxAnswer; k++) {
    if (!progress((in.size() + k) / total)) throw Cancelled();
    llama_token id = llama_sampler_sample(pick.get(), ctx.get(), -1);
    if (llama_vocab_is_eog(v, id)) break;
    char piece[256];
    int n = llama_token_to_piece(v, id, piece, sizeof piece, 0, false);
    if (n > 0) out.append(piece, n);
    const size_t text = out.find_first_not_of(" \n");
    if (text == std::string::npos) out.clear();
    else if (out.find('\n', text) != std::string::npos) break;
    feed(&id, 1);
  }
  const size_t a = out.find_first_not_of(" \n");
  if (a == std::string::npos) return "";
  return out.substr(a, out.find('\n', a) - a);
}

}  // namespace engine
