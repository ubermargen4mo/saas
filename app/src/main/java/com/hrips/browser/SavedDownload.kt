package com.hrips.browser

import org.json.JSONObject

/** Снимок изменяемой модели UI до передачи на IO. Схема совместима с downloads.json из исходного проекта. */
internal class SavedDownload(d: DownloadItem) {
    private val id = d.id
    private val name = d.name
    private val mime = d.mime
    private val status = d.status.name
    private val total = d.total
    private val done = d.done
    private val url = d.url.orEmpty()
    private val referrer = d.referrer.orEmpty()
    private val validator = d.validator.orEmpty()
    private val uri = d.uri?.toString().orEmpty()
    private val error = d.error.orEmpty()
    private val startedAt = d.startedAt
    private val finishedAt = d.finishedAt

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("mime", mime).put("status", status)
        .put("total", total).put("done", done).put("url", url).put("referrer", referrer)
        .put("validator", validator).put("uri", uri).put("error", error)
        .put("startedAt", startedAt).put("finishedAt", finishedAt)
}
