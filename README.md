# Callscribe

Android app that turns the recording of a phone call into a chat: it tells the two voices apart, transcribes them and
shows them as bubbles that follow the audio. Everything runs on the phone; the Internet is only used to download the
models. Speech in Spanish, English, Italian and Portuguese. Free software, GPL 3.0. The rest of this page is in Spanish.

---

App Android que convierte la grabación de una llamada en un chat: separa las dos voces, las pasa a texto y las muestra
en burbujas que siguen al audio. Todo ocurre en el móvil; Internet solo se usa para descargar los modelos y las versiones nuevas.

## Cómo funciona

1. `AudioDecoder`: cualquier audio que entienda Android → PCM mono de 16 kHz. Los canales se mezclan; no hace falta
   que cada persona esté en uno.
2. `Native.diarize`: Nemotron 3 Diarization (int8, vía sherpa-onnx) dice qué voz habla en cada tramo de 10 ms.
3. `Native.transcribe`: TinyASR (paquete en-es-it-pt) da el texto con el momento de cada palabra.
4. `Segmenter`: cruza ambas cosas, reduce a dos voces y forma las burbujas.

5. `Summarizer` (opcional): Gemma 4 E2B, vía llama.cpp, escribe de qué va la llamada. Va aparte y después, así que no
   retrasa la transcripción. De las llamadas muy largas lee unos 8.000 tokens: el principio y el final.

El modelo de resúmenes se eligió comparando cinco en 16 llamadas escritas a mano, 15 en español y una en inglés
(todas con las mismas instrucciones y ejemplos): Gemma 4 E2B (2,6 GB) no se equivocó en ninguna; Qwen3.5 2B (1,3 GB)
cambió el sentido de varias, y Qwen3 1.7B, Gemma 3 1B y Qwen3.5 0.8B fallaron más (estos tres, solo en las 8 primeras).

## Lo que no se entiende

- Palabra dudosa (subrayado de puntos): TinyASR da menos de un 40 % de seguridad a alguna de sus partes. La biblioteca
  no publica ese dato; `scripts/tinyasr-confianza.patch` lo añade como `conf`.
- `[No se entiende]`: Nemotron oye una voz durante 0,8 s o más y TinyASR no escribe nada.

Medido con 12 audios sintéticos (3 conversaciones, 4 niveles de ruido): las 34 marcas `[No se entiende]` caen donde
faltan palabras y cubren 401 de las 501 perdidas; de 60 palabras subrayadas, 38 estaban mal (28 % de todas las
equivocadas), y se subraya el 1,8 % de las correctas.

Al corregir un mensaje (`Correction.kt`), las palabras que no cambian conservan su momento en el audio.
Al dividirlo entre las dos personas (`Split.kt`), las conservan todas.
El principio y el final de un mensaje se ajustan a mano por décimas de segundo (`Timing.kt`).
Para colocarlos a ojo está la línea de tiempo (`Timeline.kt`): la llamada en vertical, a escala y con el dibujo del sonido.

## Modelos

No van en el APK. `ModelSource` los baja de los repositorios que los publican, detecta versiones nuevas (ETag, fecha en
el nombre o suma SHA-256) y `ModelStore` solo cambia al nuevo después de cargarlo bien. Un modelo de otra familia exige actualizar la app.

## Compilar

    scripts/setup.sh                 # bibliotecas nativas (una vez)
    ./gradlew :app:testDebugUnitTest
    ./gradlew :app:assembleRelease      # firma con LLAMADACHAT_KEYSTORE y LLAMADACHAT_KEYSTORE_PASSWORD

Con `-Pabis=x86_64` (y `scripts/setup.sh x86_64`) sale para el emulador.

Las bibliotecas nativas se compilan todas desde su código. ONNX Runtime también, porque el paquete oficial lleva dentro la
telemetría de Microsoft; `scripts/setup.sh` la deja fuera. Por eso la primera compilación tarda cerca de una hora.
La receta para F-Droid está en `fdroid/`.

Las versiones las publica GitHub (`.github/workflows/publicar.yml`) con el APK ya firmado que llega a la rama `publicar`:
comprueba la firma, el identificador y que la versión sea la del código. La clave de firma no está en GitHub.

## Identificadores

- `io.github.comcinco.callscribe`: el normal, y el de F-Droid.
- `com.comcinco.callscribe` (`-Poriginal`): el de los APK de GitHub. Son los únicos que se actualizan desde la app
  (`update/`, con el permiso y el `FileProvider` de `src/original`): mira la última versión publicada en GitHub, pregunta,
  la descarga, comprueba su SHA-256 y abre el instalador de Android. La versión de F-Droid se compila sin eso.
- `com.comcinco.llamadachat` (`-Ppuente`): el que tuvo hasta la 1.0. `Handover.kt` deja que la app `-Poriginal`, con la
  misma firma, copie sus datos.

Para pasar las llamadas de una a otra con distinta firma: «Guardar copia de seguridad» y «Restaurar una copia»
(`Backup.kt`, un ZIP con el audio y el texto de cada llamada, sin cifrar).

## Idiomas

Textos en `values-es`, `values-pt`, `values-it` y, para cualquier otro idioma, `values` (inglés). Los resúmenes salen en el
idioma del móvil (`Summarizer.PROMPTS`). La marca de «no se entiende» se guarda en cada llamada y se traduce al leerla.

## Licencia

Copyright © 2026-2027 Juan Jiménez Martínez.

Callscribe es software libre: GNU GPL, versión 3 (`LICENSE`). Creada por Juan Jiménez Martínez (comcinco) y Claude.

## Licencias de terceros

- TinyASR (código y modelo): Apache 2.0, https://github.com/dkaraush/tinyasr
- Nemotron 3 Diarization, de NVIDIA: OpenMDW 1.1, https://huggingface.co/nvidia/Nemotron-3-Diarization
- sherpa-onnx: Apache 2.0, https://github.com/k2-fsa/sherpa-onnx
- Gemma 4 E2B, de Google (cuantizado por Unsloth): Apache 2.0, https://hub.docker.com/r/ai/gemma4
- llama.cpp: MIT.
- ONNX Runtime: MIT. Silero VAD: MIT. AndroidX: Apache 2.0.

Los textos completos van en la app (`assets/notices.txt`, en «Acerca de»).
