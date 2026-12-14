package com.tiebatoolbox.android.xgif.ui

import android.app.Application
import android.net.Uri
import com.tiebatoolbox.android.xgif.core.VideoClip
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiebatoolbox.android.xgif.core.AndroidGifConverter
import com.tiebatoolbox.android.xgif.core.AndroidGifMediaStore
import com.tiebatoolbox.android.xgif.core.XAccessMode
import com.tiebatoolbox.android.xgif.core.skipExisting
import com.tiebatoolbox.android.xgif.core.XAccount
import com.tiebatoolbox.android.xgif.core.XAccountStore
import com.tiebatoolbox.android.xgif.core.XWebProof
import com.tiebatoolbox.android.xgif.core.XClient
import com.tiebatoolbox.android.xgif.core.XCookieParser
import com.tiebatoolbox.android.xgif.core.XGifLogEntry
import com.tiebatoolbox.android.xgif.core.XGifQuality
import com.tiebatoolbox.android.xgif.core.XGifSavedItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class XGifTone { READY, BUSY, SUCCESS, WARN, ERROR }

data class XGifUiState(
    val mode: XAccessMode = XAccessMode.GUEST,
    val account: XAccount? = null,
    val input: String = "",
    val quality: XGifQuality = XGifQuality.BALANCED,
    val keepMp4: Boolean = false,
    val includeQuoted: Boolean = false,
    val videoMode: Boolean = false,
    val clipStart: String = "0",
    val clipLength: String = "6",
    val isBusy: Boolean = false,
    val isVerifyingAccount: Boolean = false,
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
    val statusText: String = "免登录可下载公开帖动图和视频。账号模式仅能访问当前账号有权查看的内容。",
    val statusTone: XGifTone = XGifTone.READY,
    val logs: List<XGifLogEntry> = emptyList(),
    val savedItems: List<XGifSavedItem> = emptyList()
) {
    val clip: VideoClip? get() = VideoClip.parse(clipStart, clipLength)
    val parsedIds: List<String> get() = XClient.parseTweetIds(input)
}

class XGifViewModel(app: Application) : AndroidViewModel(app) {
    private val store = XAccountStore(app)
    private val _state = MutableStateFlow(XGifUiState())
    val state: StateFlow<XGifUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss")

    init {
        val account = store.loadAccount()
        val mode = store.loadMode()
        val quality = store.loadQuality()
        val keepMp4 = store.loadKeepMp4()
        val includeQuoted = store.loadIncludeQuoted()
        _state.value = XGifUiState(
            mode = mode,
            account = account,
            quality = quality,
            keepMp4 = keepMp4,
            includeQuoted = includeQuoted,
            statusText = when {
                mode == XAccessMode.LOGIN && account != null ->
                    "已绑定（${account.displayLabel}）· 粘贴推文链接即可批量转存循环 GIF"
                mode == XAccessMode.LOGIN ->
                    "已切换到账号模式，请先网页登录或粘贴 Cookie（也可随时切回免登录）"
                else ->
                    "免登录形态（公开推文）· 粘贴 x.com / twitter.com 帖子链接即可批量转存 GIF"
            }
        )
    }

    private fun nowTime(): String = Instant.now().atOffset(ZoneOffset.ofHours(8)).format(timeFmt)

    private fun appendLog(text: String, isError: Boolean = false) {
        _state.update { st ->
            val next = (st.logs + XGifLogEntry(nowTime(), text, isError)).takeLast(80)
            st.copy(logs = next)
        }
    }

    fun setMode(mode: XAccessMode) {
        if (_state.value.isBusy || _state.value.isVerifyingAccount) return
        store.saveMode(mode)
        val acc = _state.value.account
        _state.update {
            it.copy(
                mode = mode,
                statusText = when {
                    mode == XAccessMode.GUEST -> "已切换为「免登录」形态：仅访问 X 公开预览，不携带任何账号 Cookie。"
                    acc?.temporary == true -> "临时会话尚未验证，建议使用网页登录。"
                    acc != null -> "已切换为账号模式（${acc.displayLabel}）：按该账号的权限访问。"
                    else -> "已切换为账号模式，请先完成网页登录或粘贴 Cookie。"
                },
                statusTone = XGifTone.READY
            )
        }
    }

    fun updateInput(value: String) {
        if (_state.value.isBusy) return
        _state.update { it.copy(input = value) }
    }

    fun appendPastedText(text: String) {
        if (_state.value.isBusy || text.isBlank()) return
        _state.update { st ->
            val next = if (st.input.isBlank()) text.trim() else "${st.input.trimEnd()}\n${text.trim()}"
            st.copy(input = next)
        }
    }

    fun clearInput() {
        if (_state.value.isBusy) return
        _state.update { it.copy(input = "") }
    }

    fun setQuality(quality: XGifQuality) {
        if (_state.value.isBusy) return
        store.saveQuality(quality)
        _state.update { it.copy(quality = quality) }
    }

    fun setVideoMode(enabled: Boolean) {
        _state.update { if (it.isBusy) it else it.copy(videoMode = enabled) }
    }

    fun setClip(start: String, length: String) {
        if (start.length > 9 || length.length > 5) return
        _state.update { if (it.isBusy) it else it.copy(clipStart = start, clipLength = length) }
    }

    fun setKeepMp4(keep: Boolean) {
        if (_state.value.isBusy) return
        store.saveKeepMp4(keep)
        _state.update { it.copy(keepMp4 = keep) }
    }

    fun setIncludeQuoted(quoted: Boolean) {
        if (_state.value.isBusy) return
        store.saveIncludeQuoted(quoted)
        _state.update { it.copy(includeQuoted = quoted) }
    }

    fun saveAccountFromRawCookie(rawInput: String, onDone: (Boolean, String) -> Unit) {
        val parsed = try {
            XCookieParser.parseCredentials(rawInput)
        } catch (e: Exception) {
            onDone(false, e.message ?: "Cookie 格式无效")
            return
        }
        verifyAndSaveAccount(parsed.first, parsed.second, null, onDone)
    }

    fun verifyAndSaveAccount(authToken: String, ct0: String, proof: XWebProof?, onDone: (Boolean, String) -> Unit) {
        if (_state.value.isVerifyingAccount || _state.value.isBusy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isVerifyingAccount = true,
                    statusText = "正在校验 X 登录凭证…",
                    statusTone = XGifTone.BUSY
                )
            }
            try {
                val verified = if (proof != null) XClient.webAccount(authToken, ct0, proof)
                    else XClient.verifyAccount(authToken, ct0)
                if (verified.temporary) {
                    val msg = "校验接口返回 404。仅本次使用，未验证、未保存。建议改用网页登录。"
                    if (_state.value.account?.temporary == false) {
                        throw java.io.IOException("校验接口返回 404。保留原账号，请通过网页登录更换。")
                    }
                    _state.update { it.copy(account = verified, mode = XAccessMode.LOGIN,
                        isVerifyingAccount = false, statusText = msg, statusTone = XGifTone.WARN) }
                    onDone(false, msg)
                    return@launch
                }
                store.saveAccount(verified)
                store.saveMode(XAccessMode.LOGIN)
                _state.update {
                    it.copy(
                        account = verified,
                        mode = XAccessMode.LOGIN,
                        isVerifyingAccount = false,
                        statusText = "已绑定 ${verified.displayLabel} 并切换至账号模式。",
                        statusTone = XGifTone.SUCCESS
                    )
                }
                onDone(true, "登录成功：${verified.displayLabel}")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val msg = when (e) {
                    is java.net.SocketTimeoutException -> "连接 X 超时，请稍后重试。"
                    is java.net.UnknownHostException, is java.net.ConnectException -> "无法连接 X，请检查网络。"
                    is java.io.IOException, is IllegalStateException -> e.message ?: "X 校验失败。"
                    else -> "X 校验失败，请重新网页登录。"
                }
                _state.update {
                    it.copy(
                        isVerifyingAccount = false,
                        statusText = "登录校验失败 · $msg",
                        statusTone = XGifTone.ERROR
                    )
                }
                onDone(false, msg)
            }
        }
    }

    fun logoutAccount() {
        if (_state.value.isBusy || _state.value.isVerifyingAccount) return
        store.saveAccount(null)
        store.saveMode(XAccessMode.GUEST)
        _state.update {
            it.copy(
                account = null,
                mode = XAccessMode.GUEST,
                statusText = "已清空本机 X 登录凭证，已自动切回「免登录」形态。",
                statusTone = XGifTone.READY
            )
        }
    }

    fun startDownload() {
        val current = _state.value
        if (current.isBusy || current.isVerifyingAccount) return
        val ids = current.parsedIds
        if (ids.isEmpty()) {
            _state.update {
                it.copy(
                    statusText = "请粘贴有效的 X / Twitter 推文链接（如 https://x.com/user/status/123456）。",
                    statusTone = XGifTone.WARN
                )
            }
            return
        }
        val activeMode = current.mode
        val activeAccount = current.account
        if (activeMode == XAccessMode.LOGIN && activeAccount == null) {
            _state.update {
                it.copy(
                    statusText = "当前为账号模式但未绑定 X 账号，请先登录或切换至「免登录」形态。",
                    statusTone = XGifTone.WARN
                )
            }
            return
        }

        val clip = if (current.videoMode) current.clip ?: return else null
        val quality = current.quality
        val keepMp4 = current.keepMp4
        val includeQuoted = current.includeQuoted
        val appContext = getApplication<Application>().applicationContext

        _state.update {
            it.copy(
                isBusy = true,
                progressCurrent = 0,
                progressTotal = ids.size,
                logs = emptyList(),
                statusText = "准备处理 ${ids.size} 条推文（${activeMode.label}）…",
                statusTone = XGifTone.BUSY
            )
        }

        activeJob = viewModelScope.launch(Dispatchers.Default) {
            var savedCount = 0
            var skippedCount = 0
            var partialCount = 0
            var failedCount = 0

            try {
                if (clip != null) appendLog("视频片段 · 从 ${current.clipStart} 秒开始，最多 ${current.clipLength} 秒")
                appendLog("启动批量下载：共 ${ids.size} 条推文 · ${activeMode.label} · ${quality.label}")
                for ((idx, tweetId) in ids.withIndex()) {
                    coroutineContext.ensureActive()
                    if (idx > 0) delay(800L)
                    val stepLabel = "[${idx + 1}/${ids.size}]"
                    _state.update {
                        it.copy(
                            progressCurrent = idx,
                            statusText = "$stepLabel 正在读取推文 $tweetId…",
                            statusTone = XGifTone.BUSY
                        )
                    }
                    appendLog("$stepLabel 读取推文 $tweetId")

                    try {
                        var sourceLabel = if (activeMode == XAccessMode.LOGIN) "账号模式" else "免登录"
                        val urls = if (activeMode == XAccessMode.LOGIN && activeAccount != null) {
                            XClient.fetchGifUrlsAuthenticated(tweetId, activeAccount, includeQuoted, current.videoMode) {
                                sourceLabel = "公开预览"
                                appendLog("  账号请求未取得结果，本条使用公开预览。")
                            }
                        } else {
                            XClient.fetchGifUrlsGuest(tweetId, includeQuoted, current.videoMode)
                        }
                        if (urls.isEmpty()) {
                            skippedCount++
                            appendLog(if (clip != null) "  未找到可下载的普通 MP4 视频，请检查帖子或切换到提取动图。"
                                else "  未找到原生动图，普通视频请选择「视频转 GIF」。")
                        }
                        for ((mediaIdx, mp4Url) in urls.withIndex()) {
                            coroutineContext.ensureActive()
                            val baseName = "X_${tweetId}_${mediaIdx + 1}" + if (clip == null) "" else "_video"
                            val gifName = "${baseName}${clip?.suffix.orEmpty()}${quality.fileSuffix}.gif"
                            val mp4Name = "${baseName}.mp4"

                            val tempDir = File(appContext.cacheDir, "xgif_${UUID.randomUUID()}")
                            val tempMp4 = File(tempDir, "source.mp4")
                            val tempGif = File(tempDir, "result.gif")
                            var mp4Added = false
                            var stage = "查询相册"
                            try {
                                val existing = AndroidGifMediaStore.find(appContext, gifName)
                                val mp4 = if (keepMp4) AndroidGifMediaStore.find(appContext, mp4Name, true) else null
                                if (skipExisting(existing != null, keepMp4, mp4 != null)) {
                                    skippedCount++
                                    appendLog("  所需文件均已存在，跳过 $gifName")
                                    continue
                                }
                                if (!tempDir.mkdirs()) throw java.io.IOException("无法建立缓存目录。")
                                _state.update { it.copy(statusText = "$stepLabel 正在下载 MP4 $baseName…") }
                                appendLog("  正在下载 $baseName…")
                                stage = "下载 MP4"
                                XClient.downloadMp4(mp4Url, tempMp4)
                                var mp4Error = false
                                if (keepMp4 && mp4 == null) {
                                    try {
                                        stage = "保存 MP4"
                                        AndroidGifMediaStore.save(appContext, tempMp4, mp4Name, true)
                                        mp4Added = true
                                        appendLog("  已保存 $mp4Name")
                                    } catch (cancel: CancellationException) { throw cancel }
                                    catch (e: Exception) {
                                        if (existing != null) throw e
                                        mp4Error = true
                                        appendLog("  MP4 保存失败，继续转换 GIF。${e.message.orEmpty()}", true)
                                    }
                                }
                                val gif = existing ?: run {
                                    appendLog("  正在转为循环 GIF…")
                                    stage = "转换 GIF"
                                    AndroidGifConverter.convertMp4ToGif(tempMp4, tempGif, quality, clip = clip,
                                        onNotice = { appendLog("  $it") }) { cur, total ->
                                        _state.update { it.copy(statusText = "$stepLabel 转码 GIF $baseName（$cur / $total 帧）") }
                                    }
                                    stage = "写入相册"
                                    AndroidGifMediaStore.save(appContext, tempGif, gifName)
                                }
                                if (mp4Error) partialCount++ else savedCount++
                                val savedItem = XGifSavedItem(
                                    id = "${tweetId}_${mediaIdx}_${System.currentTimeMillis()}",
                                    tweetId = tweetId, fileName = gifName, contentUri = gif.uri.toString(),
                                    sizeBytes = gif.size, hasMp4 = mp4 != null || mp4Added, modeLabel = sourceLabel
                                )
                                _state.update { st ->
                                    st.copy(savedItems = (listOf(savedItem) + st.savedItems.filterNot { it.contentUri == savedItem.contentUri }).take(30))
                                }
                                appendLog(if (existing == null) "  已保存 ${AndroidGifMediaStore.location}/$gifName" else "  已补存 MP4，保留原 GIF")
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (e: Exception) {
                                if (mp4Added) partialCount++ else failedCount++
                                val hint = if (!keepMp4 && stage == "转换 GIF" && e !is com.tiebatoolbox.android.xgif.core.ClipRangeException)
                                    " 可勾选「同时保留 MP4」保存原视频。" else ""
                                appendLog("  $stage 失败：${e.message ?: "转码或写入失败"}$hint", isError = true)
                            } finally {
                                runCatching { tempMp4.delete() }
                                runCatching { tempGif.delete() }
                                runCatching { tempDir.deleteRecursively() }
                            }
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        failedCount++
                        appendLog("  读取失败：${e.message ?: "网络异常"}", isError = true)
                    }
                    _state.update { it.copy(progressCurrent = idx + 1) }
                }

                val summary = "完成 $savedCount 项 · 部分保存 $partialCount 项 · 跳过 $skippedCount 项 · 失败 $failedCount 项"
                appendLog(summary, isError = failedCount > 0 && savedCount == 0)
                _state.update {
                    it.copy(
                        statusText = summary,
                        statusTone = when {
                            partialCount > 0 || (failedCount > 0 && savedCount > 0) -> XGifTone.WARN
                            failedCount > 0 -> XGifTone.ERROR
                            savedCount > 0 -> XGifTone.SUCCESS
                            else -> XGifTone.WARN
                        }
                    )
                }
            } catch (cancel: CancellationException) {
                val stopped = "已停止：已保存 $savedCount 项 · 跳过 $skippedCount 项 · 失败 $failedCount 项"
                appendLog(stopped)
                _state.update { it.copy(statusText = stopped, statusTone = XGifTone.WARN) }
                throw cancel
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun convertLocalVideo(uri: Uri) {
        val current = _state.value
        if (current.isBusy || current.isVerifyingAccount || !current.videoMode) return
        val clip = current.clip ?: return
        val app = getApplication<Application>()
        _state.update { it.copy(isBusy = true, progressCurrent = 0, progressTotal = 1, logs = emptyList(),
            statusText = "正在读取所选视频…", statusTone = XGifTone.BUSY) }
        activeJob = viewModelScope.launch(Dispatchers.IO) {
            val folder = File(app.cacheDir, "xgif_${UUID.randomUUID()}")
            try {
                check(folder.mkdir()) { "无法建立缓存目录" }
                val source = File(folder, "input.mp4")
                val output = File(folder, "output.gif")
                app.contentResolver.openInputStream(uri)?.use { stream ->
                    source.outputStream().use { dest ->
                        val buf = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = stream.read(buf)
                            if (count < 0) break
                            total += count
                            check(total <= 128L * 1024 * 1024) { "本地视频超过 128 MB，请先裁剪。" }
                            dest.write(buf, 0, count)
                        }
                    }
                } ?: error("无法打开所选视频")
                appendLog("本地视频 · 从 ${current.clipStart} 秒开始，最多 ${current.clipLength} 秒")
                AndroidGifConverter.convertMp4ToGif(source, output, current.quality, clip,
                    onNotice = { appendLog(it) }) { frame, count ->
                    _state.update { it.copy(statusText = "正在转换本地视频（$frame / $count 帧）") }
                }
                coroutineContext.ensureActive()
                val name = "Clip_${System.currentTimeMillis()}${clip.suffix}${current.quality.fileSuffix}.gif"
                val gif = AndroidGifMediaStore.save(app, output, name)
                val item = XGifSavedItem(name, "", name, gif.uri.toString(), gif.size, false, "本地视频")
                appendLog("已保存 ${AndroidGifMediaStore.location}/$name")
                _state.update { it.copy(progressCurrent = 1, statusTone = XGifTone.SUCCESS,
                    statusText = "视频已转为 GIF 并保存", savedItems = (listOf(item) + it.savedItems).take(30)) }
            } catch (cancel: CancellationException) {
                _state.update { it.copy(statusText = "已停止转换", statusTone = XGifTone.WARN) }
                throw cancel
            } catch (e: Exception) {
                val msg = "视频转换失败：${e.message ?: "请确认所选文件可播放"}"
                appendLog(msg, isError = true)
                _state.update { it.copy(statusText = msg, statusTone = XGifTone.ERROR) }
            } finally {
                folder.deleteRecursively()
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun stopDownload() {
        if (!_state.value.isBusy) return
        activeJob?.cancel()
    }
}
