package com.solidplayer.core.data.scanner

import java.io.File

/**
 * 与视频位于同一目录下的外挂（旁挂）字幕文件。
 *
 * 匹配规则与 [DiskVideoScanner] 保持一致：`xxx.mkv` 匹配 `xxx.ass`、`xxx.chs.ass`、`xxx.zh-CN.srt` 等。
 */
data class SidecarSubtitle(
    /** 字幕文件绝对路径 */
    val path: String,
    /** 文件名（含扩展名） */
    val fileName: String,
    /** 小写扩展名：`ass` / `ssa` / `srt` / `vtt` */
    val extension: String,
    /** 从文件名后缀段推测出的语言/轨道标记（如 `chs` / `sc` / `zh-CN`）；同名无后缀时为 null */
    val languageHint: String?,
    /** 供字幕菜单展示的标签（如 `chs · 外挂 ASS` 或 `外挂 ASS`） */
    val label: String,
)

/**
 * 与视频同目录或 `Fonts/` 子目录下的外置字体文件（供 libass 补充加载）。
 */
data class SidecarFont(
    val path: String,
    val fileName: String,
)

/**
 * 播放前查找视频同目录下的外挂字幕与外置字体。
 *
 * 纯文件系统扫描（无 Android 框架依赖，方便 JVM 单测）：
 * 仅在当前进程拥有磁盘可读权限且 [videoPath] 存在时返回结果；
 * Android 10 分区存储等读不到目录的场景自动安全返回空列表，不抛异常、不阻塞起播。
 */
object SidecarSubtitleFinder {

    /** 可直接交给 Media3 / libass 播放的外挂文本字幕扩展名（小写）。 */
    val PLAYABLE_SUBTITLE_EXTENSIONS: Set<String> = setOf("ass", "ssa", "srt", "vtt")

    /** 支持加载给 libass 的外置字体扩展名（小写）。 */
    val FONT_EXTENSIONS: Set<String> = setOf("ttf", "otf", "ttc", "otc")

    /** 单集外置字体数量与单文件体积上限：避免异常目录拖慢起播或撑爆内存。 */
    private const val MAX_SIDE_FONTS = 64
    private const val MAX_FONT_BYTES = 32L * 1024L * 1024L

    /** 查找 [videoPath] 同目录匹配的旁挂字幕文件。 */
    fun findSubtitles(videoPath: String?): List<SidecarSubtitle> {
        if (videoPath.isNullOrBlank()) return emptyList()
        val videoFile = File(videoPath)
        val parent = videoFile.parentFile ?: return emptyList()
        val siblings = runCatching { parent.listFiles() }.getOrNull() ?: return emptyList()

        val siblingFiles = siblings
            .asSequence()
            .filter { it.isFile && !it.name.startsWith(".") && it.length() > 0L }
            .associateBy { it.name }

        return matchSubtitleFileNames(videoFile.name, siblingFiles.keys).mapNotNull { matched ->
            val file = siblingFiles[matched.fileName] ?: return@mapNotNull null
            SidecarSubtitle(
                path = file.absolutePath,
                fileName = matched.fileName,
                extension = matched.extension,
                languageHint = matched.languageHint,
                label = matched.label,
            )
        }
    }

    /**
     * 查找视频同目录及同目录 `Fonts/`（大小写不敏感）下的字体文件。
     *
     * 很多番剧外挂 ASS 会附带一个 `Fonts` 文件夹，提前注册给 libass 可显著改善特效排版还原度。
     */
    fun findFonts(videoPath: String?): List<SidecarFont> {
        if (videoPath.isNullOrBlank()) return emptyList()
        val parent = File(videoPath).parentFile ?: return emptyList()
        val children = runCatching { parent.listFiles() }.getOrNull() ?: return emptyList()

        val result = ArrayList<SidecarFont>(8)
        val seenNames = HashSet<String>()

        fun collectFrom(files: Array<File>) {
            for (file in files.sortedBy { it.name.lowercase() }) {
                if (result.size >= MAX_SIDE_FONTS) return
                if (!file.isFile || file.name.startsWith(".")) continue
                val ext = file.name.substringAfterLast('.', "").lowercase()
                if (ext !in FONT_EXTENSIONS) continue
                val size = file.length()
                if (size <= 0L || size > MAX_FONT_BYTES) continue
                val key = file.name.lowercase()
                if (seenNames.add(key)) {
                    result += SidecarFont(path = file.absolutePath, fileName = file.name)
                }
            }
        }

        // 先搜 Fonts/ 子目录（更常见的番剧外置字体约定），再补同目录散落字体
        for (child in children) {
            if (result.size >= MAX_SIDE_FONTS) break
            if (child.isDirectory && child.name.equals("fonts", ignoreCase = true)) {
                val fontFiles = runCatching { child.listFiles() }.getOrNull()
                if (fontFiles != null) collectFrom(fontFiles)
            }
        }
        if (result.size < MAX_SIDE_FONTS) {
            collectFrom(children)
        }
        return result
    }

    internal data class MatchedSubtitleName(
        val fileName: String,
        val extension: String,
        val languageHint: String?,
        val label: String,
    )

    /**
     * 纯文件名匹配逻辑（可直接 JVM 单测）。
     *
     * 规则：
     * - 字幕去掉扩展名后，与视频去扩展名后完全一致（不区分大小写），或以 `<videoBase>.` 开头；
     * - 仅保留 [PLAYABLE_SUBTITLE_EXTENSIONS]；
     * - 排序：ASS / SSA 排在 SRT / VTT 之前，同类型内精确同名优先，其余按文件名升序。
     */
    internal fun matchSubtitleFileNames(
        videoFileName: String,
        siblingFileNames: Collection<String>,
    ): List<MatchedSubtitleName> {
        val videoBase = videoFileName.substringBeforeLast('.', missingDelimiterValue = videoFileName)
        if (videoBase.isBlank()) return emptyList()
        val prefix = "$videoBase."

        return siblingFileNames
            .asSequence()
            .filter { !it.startsWith(".") }
            .mapNotNull { name ->
                val dot = name.lastIndexOf('.')
                if (dot <= 0 || dot == name.lastIndex) return@mapNotNull null
                val ext = name.substring(dot + 1).lowercase()
                if (ext !in PLAYABLE_SUBTITLE_EXTENSIONS) return@mapNotNull null
                val base = name.substring(0, dot)
                val suffix = when {
                    base.equals(videoBase, ignoreCase = true) -> ""
                    base.startsWith(prefix, ignoreCase = true) -> base.substring(prefix.length).trim()
                    else -> return@mapNotNull null
                }
                val languageHint = suffix.takeIf { it.isNotEmpty() }
                val extTag = ext.uppercase()
                val label = if (languageHint != null) {
                    "$languageHint · 外挂 $extTag"
                } else {
                    "外挂 $extTag"
                }
                MatchedSubtitleName(
                    fileName = name,
                    extension = ext,
                    languageHint = languageHint,
                    label = label,
                )
            }
            .sortedWith(
                compareBy<MatchedSubtitleName>(
                    { if (it.extension == "ass" || it.extension == "ssa") 0 else 1 },
                    { if (it.languageHint == null) 0 else 1 },
                    { it.fileName.lowercase() },
                ),
            )
            .toList()
    }
}
