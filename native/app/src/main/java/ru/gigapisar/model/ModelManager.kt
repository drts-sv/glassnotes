package ru.gigapisar.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.provider.DocumentsContract
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Скачивание и установка GigaAM v3.
 *
 * Правила, из-за которых это переписано:
 *  - докачка: недокачанный .part больше НЕ удаляется, следующая попытка продолжает
 *    запросом Range: bytes=N- (GitHub release-assets отдаёт 206);
 *  - сон: на время загрузки держим PARTIAL_WAKE_LOCK и WifiLock — иначе экран гаснет,
 *    CPU и Wi-Fi засыпают, поток рвётся по readTimeout и 224 МБ начинаются заново;
 *  - боевая модель не трогается до успеха: сначала качаем .part, проверяем размер и
 *    SHA-256, и только потом подменяем файлы и пишем .ready;
 *  - словарь маленький — его качаем целиком, без докачки.
 */
class ModelManager(
    context: Context,
) {
    private val context = context.applicationContext

    private val modelDirectory: File =
        context.getDir(ModelConfig.DIRECTORY_NAME, Context.MODE_PRIVATE)

    val modelFile: File
        get() =
            File(
                modelDirectory,
                ModelConfig.MODEL_FILE_NAME,
            )

    val preprocessorFile: File
        get() =
            File(
                modelDirectory,
                ModelConfig.PREPROCESSOR_FILE_NAME,
            )

    val tokensFile: File
        get() =
            File(
                modelDirectory,
                ModelConfig.TOKENS_FILE_NAME,
            )

    private val readyFile: File
        get() =
            File(
                modelDirectory,
                ModelConfig.READY_FILE_NAME,
            )

    private val modelPart: File
        get() =
            File(
                modelDirectory,
                "${ModelConfig.MODEL_FILE_NAME}.part",
            )

    private val tokensPart: File
        get() =
            File(
                modelDirectory,
                "${ModelConfig.TOKENS_FILE_NAME}.part",
            )

    private val preprocessorPart: File
        get() =
            File(
                modelDirectory,
                "${ModelConfig.PREPROCESSOR_FILE_NAME}.part",
            )

    @Volatile
    private var isInstalledCached: Boolean? = null

    fun isInstalled(): Boolean {
        isInstalledCached?.let { return it }

        val installed =
            try {
                if (SharedModel.isComplete(context)) {
                    // Общая папка (Загрузки/GigaAM) главнее всего: если модель общая, копий в
                    // приложении быть не должно — значит и читать надо оттуда.
                    true
                } else if (manualTree() != null) {
                    manualInstalled()
                } else {
                    readyFile.exists() &&
                        modelFile.exists() &&
                        preprocessorFile.exists() &&
                        tokensFile.exists() &&
                        modelFile.length() == ModelConfig.EXPECTED_MODEL_SIZE &&
                        preprocessorFile.length() == ModelConfig.PREPROCESSOR_SIZE
                }
            } catch (_: Throwable) {
                false
            }

        if (installed) {
            isInstalledCached = true
        }

        return installed
    }

    /** Сколько уже лежит в .part — для кнопки «Продолжить». */
    fun partialBytes(): Long = runCatching { modelPart.length() }.getOrDefault(0L)

    /**
     * Файлы прежнего движка (v3). После перехода на v4 они не нужны, а это 225 МБ на телефоне:
     * без чистки обновление «съело» бы два движка сразу.
     */
    /** Стереть приватную копию: модель уже живёт в общей папке, вторая копия — лишние 242 МБ. */
    private fun removePrivateCopies(): Int {
        var removed = 0
        privateCopies().forEach { file -> if (file.exists() && runCatching { file.delete() }.getOrDefault(false)) removed += 1 }
        isInstalledCached = null
        return removed
    }

    /** Всё, что относится к модели в приватной папке: боевые файлы, `.part`/`.alt`, флаг готовности. */
    private fun privateCopies(): List<File> {
        val base = listOf(modelFile, preprocessorFile, tokensFile, readyFile)
        val parts =
            base.flatMap { file ->
                listOf(
                    File(file.absolutePath + ".part"),
                    File(file.absolutePath + ".alt"),
                )
            }
        return base + parts + listOf(modelPart, tokensPart, preprocessorPart)
    }

    private fun removeLegacy() {
        listOf(
            "v3_e2e_ctc.int8.onnx",
            "v3_e2e_ctc.int8.onnx.part",
            "v3_e2e_ctc.int8.onnx.alt",
            "v3_e2e_ctc_vocab.txt",
            "v3_e2e_ctc_vocab.txt.part",
            "v3_e2e_ctc_vocab.txt.alt",
        ).forEach { name ->
            runCatching { File(modelDirectory, name).delete() }
        }
    }

    // ---- Модель из общей папки -------------------------------------------------------------
    // Владелец держит два приложения на GigaAM (CallScribe и GlasNote). У каждого своя приватная
    // папка, поэтому без этой части модель качалась бы дважды. Здесь — «подключить папку» через
    // SAF: файлы остаются там, где лежат, мы лишь читаем их по выданному разрешению. Копировать
    // 242 МБ в приватную папку смысла нет — это тот же расход места плюс ожидание.

    private val customPrefs
        get() = context.getSharedPreferences("model_custom", Context.MODE_PRIVATE)

    /** Папка, выбранная вручную; null — обычная приватная папка приложения. */
    fun manualTree(): Uri? =
        customPrefs
            .getString(KEY_TREE, null)
            ?.let { raw -> runCatching { Uri.parse(raw) }.getOrNull() }

    /** Как папка называется для человека: последний кусок пути. */
    fun manualDirName(): String? =
        manualTree()
            ?.lastPathSegment
            ?.substringAfterLast(':')
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }

    /** Подключить папку (uri из ACTION_OPEN_DOCUMENT_TREE) или вернуться к своей. */
    fun setManualTree(uri: Uri?) {
        customPrefs
            .edit()
            .apply {
                if (uri == null) remove(KEY_TREE) else putString(KEY_TREE, uri.toString())
            }.apply()
        isInstalledCached = null
    }

    /** Где лежит модель — для экрана настроек. */
    fun locationText(): String =
        when {
            // Общая папка главнее: если модель там, приватная и SAF-копия уже не используются.
            sharedReady() -> SharedModel.FOLDER_HUMAN
            manualDirName() != null -> "выбранная папка «${manualDirName()}»"
            else -> modelDirectory.absolutePath
        }

    /** Готова ли модель в общей папке Download/GigaAM. */
    fun sharedReady(): Boolean = SharedModel.isComplete(context)

    /** Есть ли прямой доступ к Загрузкам («Все файлы»): без него модель некуда класть. */
    fun canUseDirect(): Boolean = SharedModel.canUseDirect()

    /** Общей папке нужен режим «Все файлы»: без него вторая сторона чужие файлы не увидит. */
    fun needsStorageAccess(): Boolean = !SharedModel.canUseDirect()

    /** Экран настроек, где включается «Все файлы» для этого приложения. */
    fun storageAccessIntent(): Intent = SharedModel.accessIntent(context)

    /**
     * Автоматическое «создать общую папку»: складывает уже скачанные файлы в Download/GigaAM
     * и убирает приватную копию — иначе на телефоне лежали бы две модели по 242 МБ.
     * Если своей копии нет, а общая уже есть — ничего не делает.
     */
    suspend fun makeShared(onProgress: (Int) -> Unit = {}): Boolean =
        withContext(Dispatchers.IO) {
            if (sharedReady()) {
                // Общая папка уже полная (её сделало второе приложение) — убираем своё лишнее:
                // старый v3 (225 МБ) и приватную копию v4, если она уже скачана второй раз.
                removeLegacy()
                removePrivateCopies()
                return@withContext true
            }
            val haveLocal =
                modelFile.exists() &&
                    preprocessorFile.exists() &&
                    tokensFile.exists() &&
                    modelFile.length() == ModelConfig.EXPECTED_MODEL_SIZE
            if (!haveLocal) return@withContext false
            val copied =
                SharedModel.copyAll(context, modelDirectory) { percent, _ -> onProgress(percent) }
            if (copied < 3 || !sharedReady()) return@withContext false
            // Проверка «читается оттуда» уже прошла в sharedReady(); теперь можно убрать копию.
            removePrivateCopies()
            onProgress(100)
            Log.i(TAG, "модель выложена в общую папку: ${SharedModel.FOLDER_HUMAN} (приватная копия убрана)")
            true
        }

    /** Что убрала уборка копий. */
    data class Prune(
        val sharedReady: Boolean,
        val privateRemoved: Int,
        val manualRemoved: Int,
        val looseInShared: Int,
        val message: String,
    )

    /**
     * Убрать лишние копии модели, если модель уже лежит в общей папке (Загрузки/GigaAM):
     *  - приватная папка приложения — полностью, включая `.part`/`.alt` и старый v3;
     *  - выбранная вручную папка (SAF) — файлы модели, но только если это не сама общая папка;
     *  - в самой общей папке — мусор (`.part`, дубли «имя (1).onnx»).
     *
     * Без полной общей папки НИЧЕГО не удаляет: иначе можно остаться без модели вовсе.
     */
    suspend fun pruneCopies(): Prune =
        withContext(Dispatchers.IO) {
            if (!sharedReady()) {
                val message = "в общей папке нет модели — копии не трогаю"
                Log.i(TAG, "уборка копий: $message")
                return@withContext Prune(false, 0, 0, 0, message)
            }
            val own = removePrivateCopies()
            removeLegacy()
            val tree = manualTree()
            val manual = if (tree != null && manualDirName() != SharedModel.FOLDER_NAME) removeManualCopies(tree) else 0
            val loose = SharedModel.removeWaste(context)
            isInstalledCached = null
            val message = "приватно $own, в выбранной папке $manual, мусор в общей $loose"
            Log.i(TAG, "уборка копий модели: $message")
            Prune(true, own, manual, loose, message)
        }

    /** Удалить файлы модели из SAF-папки (саму папку не трогаем). */
    private fun removeManualCopies(tree: Uri): Int {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return 0
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val names = manualModelNames()
        var removed = 0
        runCatching {
            context.contentResolver
                .query(
                    children,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(1) ?: continue
                        if (name !in names) continue
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
                        if (runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false)) {
                            removed += 1
                        }
                    }
                }
        }
        return removed
    }

    /** Имена, под которыми модель может лежать в чужой папке: наш v4, пакет ai-babai, прежний v3 и их огрызки. */
    private fun manualModelNames(): Set<String> {
        val base =
            Kind.values().flatMap { kind -> candidates(kind) } +
                listOf(
                    "v3_e2e_ctc.int8.onnx",
                    "v3_e2e_ctc_vocab.txt",
                )
        return base.flatMap { name -> listOf(name, "$name.part", "$name.alt") }.toSet()
    }

    /** Отвязаться от общей папки: удалить файлы оттуда (останется только своя копия, если была). */
    suspend fun dropShared(): Int =
        withContext(Dispatchers.IO) {
            val removed = SharedModel.removeAll(context)
            isInstalledCached = null
            Log.i(TAG, "общая папка очищена: файлов удалено $removed")
            removed
        }

    private fun manualInstalled(): Boolean {
        val model = manualFile(Kind.MODEL) ?: return false
        if (manualFile(Kind.PREPROCESSOR) == null) return false
        if (manualFile(Kind.TOKENS) == null) return false
        // Точно наш размер или хотя бы вес взрослой модели: пакет ai-babai кладёт рядом
        // и fp32, и int4 — жёсткое равенство отсекло бы годные файлы.
        val size = sizeOf(model)
        return size == ModelConfig.EXPECTED_MODEL_SIZE || size > 100_000_000L
    }

    private fun sizeOf(uri: Uri): Long =
        runCatching {
            context.contentResolver
                .openFileDescriptor(uri, "r")
                ?.use { it.statSize }
                ?: -1L
        }.getOrDefault(-1L)

    /** Документ из подключённой папки по имени: наши имена, затем имена из пакета ai-babai. */
    private fun manualFile(kind: Kind): Uri? {
        val tree = manualTree() ?: return null
        val names = candidates(kind)
        val docId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return null
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        return runCatching {
            context.contentResolver
                .query(
                    children,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        if (cursor.getString(1) in names) {
                            return@use DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
                        }
                    }
                    null
                }
        }.getOrNull()
    }

    /**
     * Скопировать модель в общую папку (SAF-дерево), чтобы её могло взять второе приложение —
     * CallScribe и GlasNote. Пишем потоково, кусками по 1 МБ: 242 МБ в память не влезли бы.
     * Существующий файл с тем же именем перезаписываем, чтобы не плодить копии.
     */
    fun exportTo(
        tree: Uri,
        onProgress: (Int) -> Unit,
    ): List<String> {
        val resolver = context.contentResolver
        val docId =
            runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull()
                ?: throw IllegalStateException("папка не открывается")
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val files = listOf(modelFile, preprocessorFile, tokensFile).filter { it.exists() }
        val total = files.sumOf { it.length() }.coerceAtLeast(1L)
        var copiedTotal = 0L
        val names = mutableListOf<String>()
        files.forEach { file ->
            val target =
                childByName(tree, children, file.name)
                    ?: DocumentsContract.createDocument(resolver, children, "application/octet-stream", file.name)
                    ?: throw IllegalStateException("не удалось создать ${file.name} в выбранной папке")
            resolver.openOutputStream(target, "wt")?.use { out ->
                file.inputStream().buffered(1 shl 20).use { input ->
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        copiedTotal += read
                        onProgress(((copiedTotal * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            } ?: throw IllegalStateException("не удалось записать ${file.name}")
            names += file.name
        }
        return names
    }

    private fun childByName(
        tree: Uri,
        children: Uri,
        name: String,
    ): Uri? =
        runCatching {
            context.contentResolver
                .query(
                    children,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        if (cursor.getString(1) == name) {
                            return@use DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
                        }
                    }
                    null
                }
        }.getOrNull()

    private fun candidates(kind: Kind): List<String> =
        when (kind) {
            Kind.MODEL ->
                listOf(
                    ModelConfig.MODEL_FILE_NAME,
                    "model.int8.onnx",
                    "model.onnx",
                )
            Kind.PREPROCESSOR ->
                listOf(
                    ModelConfig.PREPROCESSOR_FILE_NAME,
                    "preprocessor.onnx",
                )
            Kind.TOKENS ->
                listOf(
                    ModelConfig.TOKENS_FILE_NAME,
                    "tokens.txt",
                )
        }

    /** Путь к графу для onnxruntime: свой файл или дескриптор из общей папки. */
    fun <T> withModelPath(block: (String) -> T): T = withPath(Kind.MODEL, block)

    fun <T> withPreprocessorPath(block: (String) -> T): T = withPath(Kind.PREPROCESSOR, block)

    private fun <T> withPath(
        kind: Kind,
        block: (String) -> T,
    ): T {
        // Общая папка — первая: приватные и выбранные копии удаляются уборкой, и если бы путь
        // брался из них, движок смотрел бы на несуществующий файл.
        val shared = SharedModel.withPath(context, sharedName(kind)) { path -> block(path) }
        if (shared != null) return shared
        val manual = manualFile(kind)
        if (manual == null) {
            val local = if (kind == Kind.MODEL) modelFile else preprocessorFile
            return block(local.absolutePath)
        }
        // SAF пути не даёт, но открытый дескриптор виден как /proc/self/fd/N, и нативный код
        // читает его как обычный файл — модель остаётся на месте, без копии на 242 МБ.
        val descriptor =
            context.contentResolver.openFileDescriptor(manual, "r")
                ?: throw IllegalStateException("файл модели в выбранной папке не открывается")
        try {
            return block("/proc/self/fd/${descriptor.fd}")
        } finally {
            descriptor.close()
        }
    }

    fun tokensLines(): List<String> {
        if (SharedModel.isComplete(context)) {
            return SharedModel.readLines(context, ModelConfig.TOKENS_FILE_NAME)
        }
        val manual = manualFile(Kind.TOKENS)
        if (manual == null) {
            return tokensFile.readLines(Charsets.UTF_8)
        }
        return context.contentResolver
            .openInputStream(manual)
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readLines() }
            ?: throw IllegalStateException("в выбранной папке нет словаря tokens.txt")
    }

    /** Сколько занимает модель на диске: своя папка или ничего (общая посчитана системой). */
    fun installedBytes(): Long =
        when {
            manualTree() != null || sharedReady() -> 0L
            isInstalled() -> modelFile.length() + preprocessorFile.length() + tokensFile.length()
            else -> 0L
        }

    private fun sharedName(kind: Kind): String =
        when (kind) {
            Kind.MODEL -> ModelConfig.MODEL_FILE_NAME
            Kind.PREPROCESSOR -> ModelConfig.PREPROCESSOR_FILE_NAME
            Kind.TOKENS -> ModelConfig.TOKENS_FILE_NAME
        }

    private enum class Kind { MODEL, PREPROCESSOR, TOKENS }

    suspend fun download(onProgress: suspend (Int) -> Unit) {
        withContext(Dispatchers.IO) {
            isInstalledCached = null
            // Общая папка уже полная — скачивать нечего (владелец: «чтобы не качать лишнее»).
            if (SharedModel.isComplete(context)) return@withContext
            modelDirectory.mkdirs()
            removeLegacy()

            val locks = Locks(context)
            locks.acquire()
            try {
                downloadFromMirrors(
                    urls = ModelConfig.MODEL_URLS,
                    destination = modelPart,
                    expectedSize = ModelConfig.EXPECTED_MODEL_SIZE,
                    expectedSha256 = ModelConfig.MODEL_SHA256,
                    onProgress = onProgress,
                )

                preprocessorPart.delete()
                downloadFromMirrors(
                    urls = ModelConfig.PREPROCESSOR_URLS,
                    destination = preprocessorPart,
                    expectedSize = ModelConfig.PREPROCESSOR_SIZE,
                    expectedSha256 = ModelConfig.PREPROCESSOR_SHA256,
                    onProgress = {},
                )

                tokensPart.delete()
                downloadFromMirrors(
                    urls = ModelConfig.TOKENS_URLS,
                    destination = tokensPart,
                    expectedSize = -1L,
                    expectedSha256 = ModelConfig.TOKENS_SHA256,
                    onProgress = {},
                )
                validateTokens(tokensPart)

                // Всё проверено — только теперь трогаем боевые файлы.
                readyFile.delete()
                moveFile(modelPart, modelFile)
                moveFile(preprocessorPart, preprocessorFile)
                moveFile(tokensPart, tokensFile)
                readyFile.writeText("ok")
                isInstalledCached = true
                Log.i(
                    TAG,
                    "модель установлена: %d б, препроцессор %d б, словарь %d строк".format(
                        modelFile.length(),
                        preprocessorFile.length(),
                        ModelConfig.TOKENS_COUNT,
                    ),
                )
            } catch (error: Throwable) {
                isInstalledCached = null
                // .part не удаляем: следующая попытка продолжит с этого места.
                Log.w(
                    TAG,
                    "скачивание прервано: %s (в .part %d б — продолжим отсюда)".format(
                        error.message,
                        runCatching { modelPart.length() }.getOrDefault(0L),
                    ),
                )
                throw error
            } finally {
                locks.release()
            }
        }
    }

    /**
     * Перебирает адреса по порядку. .part переиспользуется только для первого адреса:
     * у другого зеркала может лежать другой файл, поэтому перед ним всё начинается заново.
     */
    private suspend fun downloadFromMirrors(
        urls: List<String>,
        destination: File,
        expectedSize: Long,
        expectedSha256: String?,
        onProgress: suspend (Int) -> Unit,
    ) {
        var lastError: Throwable? = null
        urls.forEachIndexed { index, url ->
            // Второе зеркало пишет в отдельный .alt: .part от первого не трогаем,
            // иначе неудачная попытка обнулила бы уже скачанное.
            val target = if (index == 0) destination else File(destination.absolutePath + ".alt")
            try {
                if (index > 0) target.delete()
                downloadFileWithRetry(
                    url = url,
                    destination = target,
                    expectedSize = expectedSize,
                    onProgress = onProgress,
                )
                if (expectedSize > 0) {
                    require(target.length() == expectedSize) {
                        "Неверный размер ${target.name}: ${target.length()}, ожидалось $expectedSize"
                    }
                }
                if (expectedSha256 != null) {
                    val actualSha256 = sha256(target)
                    require(actualSha256.equals(expectedSha256, ignoreCase = true)) {
                        "SHA-256 ${target.name} не совпадает: $actualSha256"
                    }
                }
                if (target != destination) {
                    require(target.renameTo(destination)) { "Не удалось переименовать ${target.name}" }
                }
                return
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (lastError == null) lastError = error
                Log.w(TAG, "зеркало ${index + 1} не вышло: ${error.message}")
            }
        }
        throw lastError ?: IllegalStateException("Нет адреса для скачивания")
    }

    /**
     * Три попытки на адрес с паузами: сразу после старта приложения сеть ещё не готова,
     * DNS отвечает «No address associated with hostname» — это не повод бросать 90 МБ.
     */
    private suspend fun downloadFileWithRetry(
        url: String,
        destination: File,
        expectedSize: Long,
        onProgress: suspend (Int) -> Unit,
    ) {
        var lastError: Throwable? = null
        for (attempt in 1..3) {
            try {
                downloadFile(
                    url = url,
                    destination = destination,
                    expectedSize = expectedSize,
                    onProgress = onProgress,
                )
                return
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastError = error
                val reason =
                    when (error) {
                        is java.net.UnknownHostException,
                        is java.net.ConnectException,
                        is java.net.SocketTimeoutException,
                        -> "нет сети или DNS: ${error.message ?: error::class.java.simpleName}"
                        else -> error.message ?: error::class.java.simpleName
                    }
                Log.w(TAG, "попытка $attempt/3 не вышла ($reason)")
                if (attempt < 3) kotlinx.coroutines.delay(if (attempt == 1) 5_000L else 15_000L)
            }
        }
        throw lastError ?: IllegalStateException("Скачивание не удалось")
    }

    private suspend fun downloadFile(
        url: String,
        destination: File,
        expectedSize: Long,
        onProgress: suspend (Int) -> Unit,
    ) {
        var have = if (destination.exists()) destination.length() else 0L
        // .part длиннее файла — мусор от прежней версии, начинаем заново.
        if (expectedSize > 0 && have > expectedSize) {
            destination.delete()
            have = 0L
        }

        val connection =
            URL(url).openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = true
            connection.requestMethod = "GET"
            if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")

            connection.connect()

            val responseCode = connection.responseCode
            val append = have > 0 && responseCode == HttpURLConnection.HTTP_PARTIAL
            require(responseCode in 200..299) {
                "HTTP $responseCode при загрузке $url"
            }
            if (!append) have = 0L

            val contentLength = connection.contentLengthLong
            val target = if (expectedSize > 0) expectedSize else have + contentLength
            if (append) Log.i(TAG, "докачка ${destination.name} с %d б".format(have))

            BufferedInputStream(
                connection.inputStream,
                64 * 1024,
            ).use { input ->
                FileOutputStream(destination, append).use { output ->
                    val buffer =
                        ByteArray(64 * 1024)

                    var downloaded = have
                    var lastProgress = -1

                    while (true) {
                        currentCoroutineContext().ensureActive()

                        val count =
                            input.read(buffer)

                        if (count <= 0) {
                            break
                        }

                        output.write(
                            buffer,
                            0,
                            count,
                        )

                        downloaded += count

                        if (target > 0) {
                            val progress =
                                (
                                    downloaded * 100L /
                                        target
                                ).toInt()
                                    .coerceIn(0, 100)

                            if (progress != lastProgress) {
                                lastProgress = progress
                                onProgress(progress)
                            }
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    /** SHA-256 по файлу целиком: при докачке считать хеш на лету нельзя. */
    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count <= 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun validateTokens(file: File) {
        val lines =
            file
                .readLines(Charsets.UTF_8)
                .filter { it.isNotBlank() }

        require(lines.size == ModelConfig.TOKENS_COUNT) {
            "Неожиданный размер словаря: ${lines.size}, " +
                "ожидалось ${ModelConfig.TOKENS_COUNT}"
        }

        lines.forEachIndexed { index, line ->
            val separator =
                line.lastIndexOf(' ')

            require(separator > 0) {
                "Некорректная строка словаря #$index"
            }

            val id =
                line
                    .substring(
                        separator + 1,
                    ).trim()
                    .toIntOrNull()

            require(id == index) {
                "Некорректный ID словаря: " +
                    "строка=$index, id=$id"
            }

            if (index == ModelConfig.BLANK_ID) {
                val token =
                    line.substring(
                        0,
                        separator,
                    )

                require(token == "<blk>") {
                    "Последний токен должен быть <blk>, " +
                        "получен: $token"
                }
            }
        }
    }

    private fun moveFile(
        source: File,
        destination: File,
    ) {
        require(source.exists()) {
            "Файл отсутствует: ${source.absolutePath}"
        }

        if (!source.renameTo(destination)) {
            source.copyTo(
                destination,
                overwrite = true,
            )

            source.delete()
        }
    }

    /**
     * На время загрузки держим CPU и Wi-Fi. Иначе экран гаснет, устройство уходит в сон,
     * readTimeout рвёт поток — и 224 МБ начинаются заново.
     */
    private class Locks(
        private val context: Context,
    ) {
        private var wake: PowerManager.WakeLock? = null
        private var wifi: WifiManager.WifiLock? = null

        fun acquire() {
            runCatching {
                val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                wake =
                    power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GlasNote:model").apply {
                        setReferenceCounted(false)
                        acquire(45 * 60 * 1000L)
                    }
            }
            runCatching {
                val manager = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wifi =
                    manager?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "GlasNote:model")?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
            }
            Log.i(TAG, "блокировки на время загрузки: cpu=${wake?.isHeld == true}, wifi=${wifi?.isHeld == true}")
        }

        fun release() {
            runCatching { wifi?.takeIf { it.isHeld }?.release() }
            runCatching { wake?.takeIf { it.isHeld }?.release() }
        }
    }

    private companion object {
        const val TAG = "GigaAM"
        const val KEY_TREE = "tree_uri"
    }
}
