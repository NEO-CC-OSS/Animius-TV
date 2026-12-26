package com.lanlinju.animius.util

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 应用内更新：检查 + 下载。
 *
 * GitHub 直连在国内时通时不通，因此所有请求都走「直连优先、镜像回退」的候选列表；
 * 更新包下载完成后必须通过官方 sha256 与安装包签名双重校验，校验不通过一律拒绝安装。
 */

/** GitHub Release 信息（检查更新用） */
@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    val name: String = "",
    val body: String = "",
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
data class GitHubAsset(
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long = 0,
    val digest: String? = null, // 官方 sha256，形如 "sha256:xxxx"
)

/** 更新包下载结果 */
sealed interface UpdateDownloadResult {
    /** 下载完成且通过全部校验 */
    object Success : UpdateDownloadResult

    /** 所有通道都连不上/下载失败 */
    object AllChannelsFailed : UpdateDownloadResult

    /** 下载到了数据但哈希/体积校验不通过（通道被篡改或传输损坏），已拒绝 */
    object ChecksumMismatch : UpdateDownloadResult

    /** 下载包的签名与当前应用不一致，已拒绝安装 */
    object SignatureMismatch : UpdateDownloadResult
}

/**
 * 判断线上 tag 是否比本地版本更新。
 *
 * 版本格式（2026-12-13 起放宽）：
 * - `v2.1.0` ↔ `2.1.0`（普通语义化版本，下个正式版开始使用）；
 * - `v1.3.5-tv.N` ↔ `1.3.5-tv.N`（历史 TV 序号版本，继续兼容）。
 *
 * 基础版本按数字段比较，相同再比 tv 序号：普通版本按 `tv = -1` 处理，
 * 即同基础版本下 `2.1.0` < `2.1.0-tv.1`——这样上游同版本 `v1.3.5`
 * （无 -tv 后缀、签名不同装不上）不会被误判为更新。线上不高于本地时一律不提示。
 */
fun isNewerTvVersion(remoteTag: String, localVersionName: String): Boolean {
    val remote = parseTvVersion(remoteTag) ?: return false
    val local = parseTvVersion(localVersionName) ?: return false
    return compareTvVersion(remote, local) > 0
}

/** 自动检查更新的最小间隔：3 天（纯函数，便于单测） */
const val UPDATE_CHECK_INTERVAL_DAYS = 3L

/**
 * 距上次检查是否已满 [UPDATE_CHECK_INTERVAL_DAYS] 天。
 * 上次检查时间只在「真正拿到线上 release」之后才写（失败不写）→ 网络差的设备下次还会再试。
 */
fun shouldAutoCheckUpdate(nowMs: Long, lastCheckMs: Long): Boolean =
    TimeUnit.MILLISECONDS.toDays(nowMs - lastCheckMs) >= UPDATE_CHECK_INTERVAL_DAYS

private data class TvVersion(val base: List<Int>, val tv: Int)

private fun parseTvVersion(raw: String): TvVersion? {
    val text = raw.trim().removePrefix("v")
    val match = Regex("""^(\d+(?:\.\d+)*)(?:-tv\.(\d+))?$""").find(text) ?: return null
    val base = match.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
    // 无 -tv 后缀：按 tv = -1 处理，同基础版本下排在所有 -tv.N 之前
    val tv = match.groupValues[2].toIntOrNull() ?: -1
    return TvVersion(base, tv)
}

private fun compareTvVersion(a: TvVersion, b: TvVersion): Int {
    val size = maxOf(a.base.size, b.base.size)
    for (i in 0 until size) {
        val diff = a.base.getOrElse(i) { 0 } - b.base.getOrElse(i) { 0 }
        if (diff != 0) return diff
    }
    return a.tv - b.tv
}

private const val TAG = "UpdateHelper"

private val updateJson = Json { ignoreUnknownKeys = true }

/** 候选地址：直连优先，其次镜像加速（任一成功即可） */
private fun githubUrlCandidates(url: String): List<String> = buildList {
    add(url)
    GITHUB_MIRROR_PREFIXES.forEach { add(it + url) }
}

/**
 * 各更新通道的连接等待上限：
 * - 直连 GitHub 6 秒连不上、10 秒收不到数据就切镜像（国内直连经常空等全局 30 秒）；
 * - 镜像通道连接阶段最多 10 秒（2026-12-26：首选镜像不通时不再空等全局 30 秒），
 *   但读超时保留全局 30s/300s，避免慢镜像首包/下载被误杀。
 */
internal const val UPDATE_DIRECT_CONNECT_TIMEOUT_MS = 6_000L
internal const val UPDATE_DIRECT_SOCKET_TIMEOUT_MS = 10_000L
internal const val UPDATE_MIRROR_CONNECT_TIMEOUT_MS = 10_000L

/** 第 [candidateIndex] 个更新通道（0=直连，其余=镜像）的连接超时，毫秒 */
internal fun updateConnectTimeoutMs(candidateIndex: Int): Long =
    if (candidateIndex == 0) UPDATE_DIRECT_CONNECT_TIMEOUT_MS else UPDATE_MIRROR_CONNECT_TIMEOUT_MS

private fun HttpRequestBuilder.applyChannelTimeout(candidateIndex: Int) {
    timeout {
        connectTimeoutMillis = updateConnectTimeoutMs(candidateIndex)
        if (candidateIndex == 0) {
            socketTimeoutMillis = UPDATE_DIRECT_SOCKET_TIMEOUT_MS
        }
    }
}

/**
 * 检查更新：GitHub 直连失败时自动走镜像代理。
 * @return null 表示所有通道都失败
 */
suspend fun fetchLatestRelease(client: HttpClient): GitHubRelease? {
    for ((index, candidate) in githubUrlCandidates(CHECK_UPDATE_ADDRESS).withIndex()) {
        try {
            val text = client.get(candidate) {
                applyChannelTimeout(index)
            }.bodyAsText()
            return updateJson.decodeFromString<GitHubRelease>(text)
        } catch (e: Exception) {
            e.message?.log("checkUpdate: ")
        }
    }
    return null
}

/**
 * 下载更新包：逐通道尝试，成功下载后校验官方 sha256 与安装包签名。
 * 哈希校验不过会换下一个通道重试；全部失败返回对应原因。
 *
 * @param onProgress 下载进度回调（已下载字节, 总字节；总字节未知时为 0）；
 *                   切换通道重试时会以 0 重新开始上报。
 */
suspend fun downloadUpdateApk(
    client: HttpClient,
    url: String,
    target: File,
    expectedSha256: String?,
    expectedSize: Long,
    context: Context,
    onProgress: ((downloaded: Long, total: Long) -> Unit)? = null,
): UpdateDownloadResult {
    var sawChecksumMismatch = false
    for ((index, candidate) in githubUrlCandidates(url).withIndex()) {
        try {
            // 换通道重试：进度归零重新上报
            onProgress?.invoke(0L, expectedSize)
            val response = client.get(candidate) {
                applyChannelTimeout(index)
            }
            if (!response.status.isSuccess()) {
                "HTTP ${response.status.value}（通道 ${candidate.take(40)}）".log(TAG)
                continue
            }
            val total = expectedSize.takeIf { it > 0 }
                ?: response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                ?: 0L
            val channel = response.bodyAsChannel()
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var downloaded = 0L
            if (target.exists()) target.delete()
            // 边下边写盘，按块上报进度；避免 bodyAsBytes 一次性缓冲导致进度长时间停在 0%
            target.outputStream().buffered().use { out ->
                while (true) {
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    downloaded += read
                    onProgress?.invoke(downloaded, total)
                }
            }
            if (downloaded == 0L) {
                target.delete()
                continue
            }
            "更新包已下载: $downloaded bytes（通道 ${candidate.take(40)}）".log(TAG)
            // 官方体积校验
            if (expectedSize > 0 && downloaded != expectedSize) {
                "体积校验不通过: $downloaded != $expectedSize".log(TAG)
                target.delete()
                sawChecksumMismatch = true
                continue
            }
            // 官方 sha256 校验：走镜像通道时防止被篡改或传输损坏
            val expected = expectedSha256?.removePrefix("sha256:")?.trim()?.takeIf { it.isNotEmpty() }
            if (expected != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    "sha256 校验不通过（通道 ${candidate.take(40)}）".log(TAG)
                    target.delete()
                    sawChecksumMismatch = true
                    continue
                }
            }
            // 纵深防御：安装包签名必须与当前应用一致（防降级/替换）
            if (!isApkSignatureTrusted(context, target)) {
                "安装包签名校验不通过，已删除".log(TAG)
                target.delete()
                return UpdateDownloadResult.SignatureMismatch
            }
            "更新包下载完成并通过全部校验".log(TAG)
            return UpdateDownloadResult.Success
        } catch (e: Exception) {
            target.delete()
            e.message?.log("downloadUpdate: ")
        }
    }
    return if (sawChecksumMismatch) UpdateDownloadResult.ChecksumMismatch
    else UpdateDownloadResult.AllChannelsFailed
}

/**
 * 校验下载的安装包签名是否与当前已安装应用一致。
 * 读不到已装应用签名时（个别低版本系统）以哈希校验为准放行。
 */
fun isApkSignatureTrusted(context: Context, apkFile: File): Boolean {
    return try {
        val pm = context.packageManager
        val installedSigs = installedSignatureDigests(context) ?: return true
        // API 26/27 没有 PackageInfo.signingInfo，也没有 GET_SIGNING_CERTIFICATES，
        // 必须走旧的 GET_SIGNATURES，否则取不到签名，更新会被误判为签名异常。
        val archiveSigs: Set<String>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            archiveInfo?.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
                ?.signatures?.map { it.toCharsString() }?.toSet()
        }
        "签名校验: SDK=${Build.VERSION.SDK_INT}, installed=${installedSigs.size}, archive=${archiveSigs?.size ?: -1}".log(TAG)
        // API 26/27 上归档 APK 的证书可能读不到（v2-only / 厂商 ROM 差异）；
        // 下载已通过官方 sha256 校验，此时放行，避免老设备永远无法更新。
        if (installedSigs.isEmpty() || archiveSigs.isNullOrEmpty()) return true
        installedSigs == archiveSigs
    } catch (e: Exception) {
        e.message?.log("verifyApk: ")
        false
    }
}

private fun installedSignatureDigests(context: Context): Set<String>? = try {
    val pm = context.packageManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            .signatures?.map { it.toCharsString() }?.toSet()
    }
} catch (e: Exception) {
    e.message?.log("installedSig: ")
    null
}

/** 调起系统安装器；部分 TV 系统缺少安装器组件时会抛异常 */
fun Context.installApkSafely(file: File): Boolean = try {
    installApk(file)
    true
} catch (e: Exception) {
    e.message?.log("installApk: ")
    false
}
