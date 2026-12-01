package ru.gigapisar.model

object ModelConfig {
    const val DIRECTORY_NAME = "gigaam"

    // GigaAM v4 (ai-sage/GigaAM-v4, ONNX-пакет ai-babai/gigaam-v4-onnx v0.3.1, ctc-e2e).
    // Отличие от v3: мел-фронтенд больше не считаем сами — он лежит в preprocessor.onnx,
    // а словарь стал посимвольным: 146 классов с пунктуацией вместо 257 BPE-кусков.
    const val MODEL_FILE_NAME = "v4_e2e_ctc.int8.onnx"
    const val PREPROCESSOR_FILE_NAME = "v4_preprocessor.onnx"
    const val TOKENS_FILE_NAME = "v4_e2e_ctc_tokens.txt"
    const val READY_FILE_NAME = ".ready"

    // Основное зеркало — своё (github.com/drts-sv/GigaAM, тег model-v4): чужой аккаунт может
    // исчезнуть в любой момент. Hugging Face — вторым: быстрее GitHub CDN, но пути у него
    // другие, поэтому адрес собирается отдельно от имени файла. Байты у обоих зеркал одни и те
    // же (сверено по SHA-256 из SHA256SUMS пакета).
    private const val GITHUB_V4 = "https://github.com/drts-sv/GigaAM/releases/download/model-v4/"
    private const val HUGGING_FACE_V4 =
        "https://huggingface.co/ai-babai/gigaam-v4-onnx/resolve/v0.3.1/ctc-e2e/"

    val MODEL_URLS =
        listOf(
            GITHUB_V4 + MODEL_FILE_NAME,
            HUGGING_FACE_V4 + "model.int8.onnx?download=true",
        )

    val PREPROCESSOR_URLS =
        listOf(
            GITHUB_V4 + PREPROCESSOR_FILE_NAME,
            HUGGING_FACE_V4 + "preprocessor.onnx?download=true",
        )

    val TOKENS_URLS =
        listOf(
            GITHUB_V4 + TOKENS_FILE_NAME,
            HUGGING_FACE_V4 + "tokens.txt?download=true",
        )

    const val EXPECTED_MODEL_SIZE = 242_080_937L
    const val MODEL_SHA256 =
        "0f61ec8ca69517cb68e24531c5000053b80ab84cf7071cc294571edfae493462"

    const val PREPROCESSOR_SIZE = 456_066L
    const val PREPROCESSOR_SHA256 =
        "16766f24ee0b35f680854a1798e65dfc011fe818094b3e29c9fc3a86871d3a7b"

    const val TOKENS_SHA256 =
        "c6a37fab667d53c37e66835c90083808daa116c3993c5e93ce518b5a3896de6e"

    const val TOKENS_COUNT = 146
    const val BLANK_ID = 145
}
