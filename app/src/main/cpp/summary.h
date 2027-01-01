// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

#pragma once
#include <functional>
#include <string>

// Resumen de una conversación con un modelo de lenguaje local (GGUF, vía llama.cpp).
namespace engine {

// [libs]: carpeta con las variantes de ggml para cada procesador; vacía si van enlazadas.
// [before] y [after] son las partes fijas de la petición; solo se recorta [talk], por el centro, si no cabe.
// Devuelve la primera línea de la respuesta.
std::string summarize(const std::string &model, const std::string &libs, const std::string &before,
                      const std::string &talk, const std::string &after, int threads,
                      const std::function<bool(float)> &progress);

void check_summary(const std::string &model, const std::string &libs);

}  // namespace engine
