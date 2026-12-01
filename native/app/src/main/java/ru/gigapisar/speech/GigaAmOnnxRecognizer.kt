package ru.gigapisar.speech

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import ru.gigapisar.audio.AudioChunker
import ru.gigapisar.audio.AudioRecorder
import ru.gigapisar.model.ModelConfig
import ru.gigapisar.model.ModelManager
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * GigaAM v4 (ctc-e2e, int8). Два графа: preprocessor.onnx считает лог-мел (64 бина) из волны,
 * model.int8.onnx выдаёт CTC log_probs (146 классов). Свой мел больше не нужен — и это главное
 * упрощение против v3: расхождений с эталоном быть не может, потому что мел считает сам пакет.
 */
class GigaAmOnnxRecognizer(
    context: Context,
    private val modelManager: ModelManager =
        ModelManager(context),
) {
    // onnxruntime-android ships Microsoft telemetry (1DS); the app must send nothing anywhere.
    private val environment =
        OrtEnvironment.getEnvironment().apply { setTelemetry(false) }

    private var session: OrtSession? = null
    private var frontSession: OrtSession? = null
    private var tokens: List<String>? = null

    /**
     * Any length: a take longer than the model hears at once is cut at pauses into
     * pieces of up to [CHUNK_SECONDS], recognized one by one and joined.
     */
    @Synchronized
    fun transcribe(pcm: ShortArray): String {
        require(pcm.isNotEmpty()) {
            "Empty audio"
        }
        val pieces = AudioChunker.bounds(pcm, AudioRecorder.SAMPLE_RATE, CHUNK_SECONDS)
        if (pieces.size == 1) return transcribePiece(pcm)
        return pieces
            .map { range -> transcribePiece(pcm.copyOfRange(range.first, range.last + 1)).trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
    }

    private fun transcribePiece(pcm: ShortArray): String {
        if (pcm.size < AudioRecorder.SAMPLE_RATE / 10) return ""

        require(
            pcm.size <=
                AudioRecorder.SAMPLE_RATE * 25,
        ) {
            "Audio is longer than 25 seconds"
        }

        val front = getFrontSession()
        val asr = getSession()
        val currentTokens = getTokens()

        val wave =
            FloatArray(pcm.size) { index -> pcm[index] / 32768.0f }

        val waveTensor =
            OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(wave),
                longArrayOf(1L, wave.size.toLong()),
            )

        val waveLengthTensor =
            OnnxTensor.createTensor(
                environment,
                LongBuffer.wrap(longArrayOf(wave.size.toLong())),
                longArrayOf(1L),
            )

        try {
            front.run(
                mapOf(
                    "waveforms" to waveTensor,
                    "waveform_lengths" to waveLengthTensor,
                ),
            ).use { frontResult ->
                // Выходы препроцессора: [0] — лог-мел [1, 64, T], [1] — длины кадров.
                val features =
                    frontResult.get(0) as OnnxTensor

                val featureLengths =
                    frontResult.get(1) as OnnxTensor

                asr.run(
                    mapOf(
                        "features" to features,
                        "feature_lengths" to featureLengths,
                    ),
                ).use { result ->
                    @Suppress("UNCHECKED_CAST")
                    val logProbs =
                        result.get(0).value as Array<Array<FloatArray>>

                    // encoded_lengths — тензор [1] INT64. ORT отдаёт его то как long[], то как
                    // long[][]: форма зависит от ранга, который он вывел. Терпим оба.
                    val lengths =
                        result.get(1).value

                    val frames =
                        when (lengths) {
                            is LongArray -> lengths.firstOrNull() ?: logProbs[0].size.toLong()
                            is Array<*> ->
                                ((lengths.firstOrNull() as? LongArray)?.firstOrNull()
                                    ?: logProbs[0].size.toLong())
                            else -> logProbs[0].size.toLong()
                        }.toInt().coerceIn(0, logProbs[0].size)

                    return decodeCtc(
                        output = logProbs[0],
                        frames = frames,
                        vocabulary = currentTokens,
                    )
                }
            }
        } finally {
            waveTensor.close()
            waveLengthTensor.close()
        }
    }

    @Synchronized
    private fun getFrontSession(): OrtSession {
        frontSession?.let { return it }

        check(modelManager.isInstalled()) {
            "GigaAM model is not installed"
        }

        val options =
            OrtSession.SessionOptions()

        options.setIntraOpNumThreads(threads())
        options.setInterOpNumThreads(1)

        val created =
            modelManager.withPreprocessorPath { path ->
                environment.createSession(path, options)
            }

        options.close()

        frontSession = created

        return created
    }

    @Synchronized
    private fun getSession(): OrtSession {
        session?.let { return it }

        check(modelManager.isInstalled()) {
            "GigaAM model is not installed"
        }

        val options =
            OrtSession.SessionOptions()

        options.setIntraOpNumThreads(threads())
        options.setInterOpNumThreads(1)
        android.util.Log.i("GlasNotesDev", "сессия распознавания: потоков %d".format(threads()))

        val created =
            modelManager.withModelPath { path ->
                environment.createSession(path, options)
            }

        options.close()

        session = created

        return created
    }

    /**
     * Число потоков — настройка владельца (ползунок «Потоки распознавания»). 0 значит
     * «по умолчанию»: один поток, потому что на v3 именно он давал и быстрый старт модели,
     * и устойчивое время. Больше потоков — быстрее распознавание и выше шанс подёргивания
     * развёртки; меньше — плавнее экран.
     */
    private fun threads(): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        return if (intraOpThreads > 0) intraOpThreads.coerceIn(1, cores) else 1
    }

    private fun getTokens(): List<String> {
        tokens?.let { return it }

        val loaded =
            arrayOfNulls<String>(ModelConfig.TOKENS_COUNT)

        modelManager
            .tokensLines()
            .filter { it.isNotBlank() }
            .forEach { line ->
                val separator =
                    line.lastIndexOf(' ')

                require(separator > 0) {
                    "Некорректная строка словаря: $line"
                }

                val id =
                    line
                        .substring(
                            separator + 1,
                        ).trim()
                        .toInt()

                require(id in loaded.indices) {
                    "ID вне словаря: $id"
                }

                loaded[id] =
                    line.substring(
                        0,
                        separator,
                    )
            }

        val result =
            loaded.map { token ->
                requireNotNull(token) {
                    "В словаре нет токена"
                }
                token
            }

        tokens = result

        return result
    }

    private fun decodeCtc(
        output: Array<FloatArray>,
        frames: Int,
        vocabulary: List<String>,
    ): String {
        val blankId =
            ModelConfig.BLANK_ID

        val pieces =
            StringBuilder()

        var previousId = -1

        for (time in 0 until frames) {
            val logits =
                output[time]

            var bestId = 0
            var bestValue =
                Float.NEGATIVE_INFINITY

            for (id in logits.indices) {
                val value =
                    logits[id]

                if (value > bestValue) {
                    bestValue = value
                    bestId = id
                }
            }

            // CTC blank
            if (bestId == blankId) {
                previousId = -1
                continue
            }

            // CTC collapse repeated token
            if (bestId == previousId) {
                continue
            }

            previousId = bestId

            if (bestId >= vocabulary.size) {
                continue
            }

            val token =
                vocabulary[bestId]

            if (token.isEmpty() || token == "<blk>") {
                continue
            }

            pieces.append(
                token.replace(
                    "▁",
                    " ",
                ),
            )
        }

        return pieces
            .toString()
            .replace(
                Regex("\\s+"),
                " ",
            ).trim()
    }

    @Synchronized
    fun close() {
        session?.close()
        session = null
        frontSession?.close()
        frontSession = null
    }

    companion object {

        /** Сколько потоков давать сессии распознавания: 0 - по умолчанию (один). */

        @Volatile

        var intraOpThreads: Int = 0

        /** A little under the model's 25 seconds, so a cut at the limit never trips it. */
        const val CHUNK_SECONDS = 24.0
    }
}
