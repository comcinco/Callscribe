// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

#pragma once
#include <cstdint>
#include <functional>
#include <stdexcept>
#include <string>
#include <vector>

// Motor local: separa hablantes (Nemotron 3 Diarization vía sherpa-onnx) y transcribe (TinyASR).
// Entrada: fichero PCM s16le mono a 16 kHz, leído a trozos para no cargar llamadas largas en memoria.
namespace engine {

// Recibe el avance (0..1). Devuelve false para cancelar.
using Progress = std::function<bool(float)>;

struct Cancelled : std::runtime_error {
  Cancelled() : std::runtime_error("cancelled") {}
};

// Un byte por tramo de 10 ms; el bit i indica que habla la voz i.
std::vector<uint8_t> diarize(const std::string &model, const std::string &pcm, int threads,
                             int chunk_ms, const Progress &progress);

// JSON: [{"text","start","end"}, ...] con tiempos en segundos.
std::string transcribe(const std::string &asr, const std::string &vad, const std::string &pcm,
                       const std::string &lang, int threads, const Progress &progress);

// Cargan el modelo y lo sueltan; lanzan std::runtime_error si no sirve.
void check_text(const std::string &asr, const std::string &vad);
void check_voices(const std::string &model);

}  // namespace engine
