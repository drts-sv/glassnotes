package ru.gigapisar.model

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import java.io.File
import java.io.IOException

/**
 * Общая папка с моделью: одна копия GigaAM на все приложения владельца (GlasNote и CallScribe).
 *
 * Почему так, а не SAF: выбор папки — диалог, а нужна автоматика («создать общую папку» должна
 * уметь кнопка). Два пути:
 *
 *  1. **Прямой путь** `Download/GigaAM` — когда системе выдано «Все файлы»
 *     (MANAGE_EXTERNAL_STORAGE). Одноразовая галочка в настройках Android, зато дальше всё само:
 *     файлы обычные, onnxruntime читает их по обычному пути, копирование — обычное.
 *  2. **MediaStore.Downloads** — без разрешений, но приложение видит только СВОИ записи: чужие
 *     файлы в Загрузках другому приложению недоступны (проверено на телефоне — CallScribe положил
 *     модель, GlasNote её не увидел). Запасной путь, когда галочку не дали.
 *
 * Путь в файловом менеджере владельца — «Загрузки/GigaAM».
 */
object SharedModel {
    /** Имя папки внутри Загрузок: и для прямого пути, и для MediaStore. */
    const val FOLDER_NAME = "GigaAM"

    const val FOLDER_HUMAN = "Загрузки/$FOLDER_NAME"

    /** RELATIVE_PATH для MediaStore (запасной путь). */
    private const val FOLDER_MEDIA = "Download/GigaAM/"

    private val names =
        listOf(
            ModelConfig.MODEL_FILE_NAME to "application/octet-stream",
            ModelConfig.PREPROCESSOR_FILE_NAME to "application/octet-stream",
            ModelConfig.TOKENS_FILE_NAME to "text/plain",
        )

    val fileNames: List<String> get() = names.map { it.first }

    // ---- Прямой путь ------------------------------------------------------------------------

    fun sharedDir(): File =
        File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            FOLDER_NAME,
        )

    /** На Android 11+ прямой доступ к Загрузкам даёт только режим «Все файлы». */
    fun canUseDirect(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }

    /** Готовый каталог прямого доступа (создан) или null, если прав нет. */
    fun directDir(): File? {
        if (!canUseDirect()) return null
        val dir = sharedDir()
        return if (dir.exists() || dir.mkdirs()) dir else null
    }

    /** Экран системных настроек, где включается «Все файлы». */
    fun accessIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }

    // ---- Чтение -----------------------------------------------------------------------------

    /** Все три файла на месте и модель не обрезана. */
    fun isComplete(context: Context): Boolean {
        directDir()?.let { dir ->
            val model = File(dir, ModelConfig.MODEL_FILE_NAME)
            if (!model.exists()) return false
            if (!File(dir, ModelConfig.PREPROCESSOR_FILE_NAME).exists()) return false
            if (!File(dir, ModelConfig.TOKENS_FILE_NAME).exists()) return false
            val size = model.length()
            // Точно наш размер или хотя бы вес взрослой модели: рядом могут лежать fp32/int4.
            return size == ModelConfig.EXPECTED_MODEL_SIZE || size > 100_000_000L
        }
        return mediaComplete(context)
    }

    /** Сколько занимает общая папка (для экрана настроек). */
    fun bytes(): Long =
        directDir()?.let { dir ->
            fileNames.sumOf { name -> File(dir, name).let { if (it.exists()) it.length() else 0L } }
        } ?: 0L

    /** Путь к файлу для onnxruntime: обычный путь либо `/proc/self/fd/N` для MediaStore. */
    fun <T> withPath(
        context: Context,
        name: String,
        block: (String) -> T,
    ): T? {
        directDir()?.let { dir ->
            val file = File(dir, name)
            if (file.exists()) return block(file.absolutePath)
        }
        val uri = find(context, name) ?: return null
        val descriptor =
            context.contentResolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("файл $name в общей папке не открывается")
        try {
            return block("/proc/self/fd/${descriptor.fd}")
        } finally {
            descriptor.close()
        }
    }

    fun readLines(
        context: Context,
        name: String,
    ): List<String> {
        directDir()?.let { dir ->
            val file = File(dir, name)
            if (file.exists()) return file.readLines(Charsets.UTF_8)
        }
        val uri = find(context, name) ?: throw IllegalStateException("в общей папке нет $name")
        return context.contentResolver
            .openInputStream(uri)
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readLines() }
            ?: throw IllegalStateException("файл $name в общей папке не читается")
    }

    // ---- Запись -----------------------------------------------------------------------------

    /**
     * Создать/переписать набор в общей папке из локального каталога модели.
     * Возвращает число положенных файлов; прогресс — проценты по набору.
     */
    fun copyAll(
        context: Context,
        sourceDir: File,
        onProgress: (Int, String) -> Unit = { _, _ -> },
    ): Int {
        val dir = directDir()
        if (dir != null) {
            var copied = 0
            names.forEachIndexed { index, (name, _) ->
                val source = File(sourceDir, name)
                if (!source.exists() || source.length() <= 0L) {
                    onProgress(((index + 1) * 100) / names.size, name)
                    return@forEachIndexed
                }
                val target = File(dir, name)
                if (target.exists() && target.length() == source.length()) {
                    copied += 1
                    onProgress(((index + 1) * 100) / names.size, name)
                    return@forEachIndexed
                }
                // Через .part: оборванная запись не должна выглядеть готовым файлом.
                val temp = File(dir, "$name.part")
                source.inputStream().use { input ->
                    temp.outputStream().use { output -> input.copyTo(output, 1 shl 16) }
                }
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) throw IOException("не удалось записать ${target.name}")
                copied += 1
                onProgress(((index + 1) * 100) / names.size, name)
            }
            return copied
        }
        return mediaCopyAll(context, sourceDir, onProgress)
    }

    /**
     * Убрать из общей папки всё, что не является нашей моделью: `.part`/`.alt` от оборванных
     * копий и дубли вида «v4_e2e_ctc (1).int8.onnx», которые MediaStore плодит при повторной
     * вставке. Возвращает число удалённых файлов. Вызывать только когда модель в общей папке
     * полная (иначе можно остаться без неё).
     */
    fun removeWaste(context: Context): Int {
        val dir = directDir() ?: return 0
        val keep = fileNames.toSet()
        var removed = 0
        dir.listFiles()?.forEach { file ->
            if (!file.isFile || file.name in keep) return@forEach
            val looksLikeModel =
                file.name.endsWith(".part") ||
                    file.name.endsWith(".alt") ||
                    file.name.contains("e2e_ctc", ignoreCase = true) ||
                    file.name.contains("preprocessor", ignoreCase = true) ||
                    file.name.endsWith(".onnx") ||
                    file.name.contains("tokens", ignoreCase = true)
            if (looksLikeModel && file.delete()) removed += 1
        }
        return removed
    }

    fun removeAll(context: Context): Int {
        directDir()?.let { dir ->
            var removed = 0
            fileNames.forEach { name -> if (File(dir, name).delete()) removed += 1 }
            return removed
        }
        var removed = 0
        fileNames.forEach { name ->
            val uri = find(context, name) ?: return@forEach
            if (runCatching { context.contentResolver.delete(uri, null, null) }.getOrDefault(0) > 0) removed += 1
        }
        return removed
    }

    // ---- MediaStore: запасной путь ----------------------------------------------------------

    private fun collection(): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }

    /** Есть ли файл с таким именем в общей папке (только свои записи MediaStore). */
    fun find(
        context: Context,
        name: String,
    ): Uri? =
        runCatching {
            context.contentResolver
                .query(
                    collection(),
                    arrayOf(MediaStore.Downloads._ID),
                    "${MediaStore.Downloads.RELATIVE_PATH}=? AND ${MediaStore.Downloads.DISPLAY_NAME}=?",
                    arrayOf(FOLDER_MEDIA, name),
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) ContentUris.withAppendedId(collection(), cursor.getLong(0)) else null
                }
        }.getOrNull()

    fun sizeOf(
        context: Context,
        uri: Uri,
    ): Long =
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        }.getOrNull() ?: -1L

    private fun mediaComplete(context: Context): Boolean {
        val model = find(context, ModelConfig.MODEL_FILE_NAME) ?: return false
        if (find(context, ModelConfig.PREPROCESSOR_FILE_NAME) == null) return false
        if (find(context, ModelConfig.TOKENS_FILE_NAME) == null) return false
        val size = sizeOf(context, model)
        return size == ModelConfig.EXPECTED_MODEL_SIZE || size > 100_000_000L
    }

    /**
     * Создать/переписать файл в общей папке через MediaStore.
     * Перезапись — через удаление: `openOutputStream` не обрезает хвост старого файла.
     */
    private fun mediaPut(
        context: Context,
        name: String,
        mime: String,
        source: File,
    ): Uri {
        find(context, name)?.let { old -> runCatching { context.contentResolver.delete(old, null, null) } }
        val values =
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, FOLDER_MEDIA)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
            }
        val uri =
            context.contentResolver.insert(collection(), values)
                ?: throw IOException("не удалось создать $name в общей папке")
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out, 1 shl 16) }
            } ?: throw IOException("общая папка не открылась на запись")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
        } catch (error: Throwable) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            throw error
        }
        return uri
    }

    private fun mediaCopyAll(
        context: Context,
        sourceDir: File,
        onProgress: (Int, String) -> Unit,
    ): Int {
        var copied = 0
        names.forEachIndexed { index, (name, mime) ->
            val source = File(sourceDir, name)
            if (!source.exists() || source.length() <= 0L) {
                onProgress(((index + 1) * 100) / names.size, name)
                return@forEachIndexed
            }
            mediaPut(context, name, mime, source)
            copied += 1
            onProgress(((index + 1) * 100) / names.size, name)
        }
        return copied
    }
}
