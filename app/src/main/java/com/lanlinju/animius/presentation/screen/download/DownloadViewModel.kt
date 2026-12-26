package com.lanlinju.animius.presentation.screen.download

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lanlinju.animius.domain.model.Download
import com.lanlinju.animius.domain.repository.RoomRepository
import com.lanlinju.animius.util.DownloadPaths
import com.lanlinju.animius.util.Resource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DownloadViewModel @Inject constructor(
    private val roomRepository: RoomRepository
) : ViewModel() {
    private val _downloadList: MutableStateFlow<Resource<List<Download>>> =
        MutableStateFlow(value = Resource.Loading)

    val downloadList: StateFlow<Resource<List<Download>>>
        get() = _downloadList

    init {
        getAllDownloads()
    }

    private fun getAllDownloads() {
        viewModelScope.launch {
            roomRepository.getDownloads().collect {
                _downloadList.value = Resource.Success(it)
            }
        }
    }

    /**
     * 删除整部番的下载：只删该番自己的目录 `{base}/{mode}/{title}`。
     *
     * 两个 base 都试（内置 `files/download` 与公开 `Downloads/Animius`：历史下载可能落在另一处）；
     * 删除前过 [DownloadPaths.isSafeAnimeDir] 越界检查，命中则递归删，未命中不删。
     */
    fun deleteDownload(download: Download, context: Context) {
        viewModelScope.launch {
            val bases = listOfNotNull(
                DownloadPaths.internalBase(context),
                DownloadPaths.publicBase(context),
            )
            bases.forEach { base ->
                DownloadPaths.animeDirsToDelete(base, download.sourceMode, download.title)
                    .forEach { dir -> runCatching { dir.deleteRecursively() } }
            }
            roomRepository.deleteDownload(download.detailUrl)
        }
    }
}
