package com.lumisera.downloader

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class DownloadRecord(
    val id: String,
    val title: String,
    val url: String,
    val state: String,
    val mediaUri: String?,
    val updatedAt: Long,
    val error: String?
)

object DownloadHistory {
    private const val PREFS = "download_history"
    private const val KEY_RECORDS = "records"
    private const val TAG = "DownloadHistory"

    @Synchronized
    fun all(context: Context): List<DownloadRecord> {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECORDS, "[]") ?: "[]"
        return try {
            val array = JSONArray(encoded)
            (0 until array.length()).mapNotNull { index ->
                val value = array.optJSONObject(index) ?: return@mapNotNull null
                DownloadRecord(
                    id = value.getString("id"),
                    title = value.getString("title"),
                    url = value.getString("url"),
                    state = value.getString("state"),
                    mediaUri = value.optString("mediaUri").takeIf(String::isNotEmpty),
                    updatedAt = value.getLong("updatedAt"),
                    error = value.optString("error").takeIf(String::isNotEmpty)
                )
            }
        } catch (error: JSONException) {
            Log.e(TAG, "Unable to read download history", error)
            emptyList()
        }
    }

    @Synchronized
    fun put(context: Context, record: DownloadRecord) {
        val records = all(context).filterNot { it.id == record.id }.toMutableList()
        records.add(record)
        val json = JSONArray()
        records.sortedByDescending(DownloadRecord::updatedAt).take(200).forEach { item ->
            json.put(
                JSONObject()
                    .put("id", item.id)
                    .put("title", item.title)
                    .put("url", item.url)
                    .put("state", item.state)
                    .put("mediaUri", item.mediaUri)
                    .put("updatedAt", item.updatedAt)
                    .put("error", item.error)
            )
        }
        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_RECORDS, json.toString()).commit()
        ) { "Failed to persist download history" }
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        val records = all(context).filterNot { it.id == id }
        val json = JSONArray()
        records.forEach { item ->
            json.put(
                JSONObject()
                    .put("id", item.id)
                    .put("title", item.title)
                    .put("url", item.url)
                    .put("state", item.state)
                    .put("mediaUri", item.mediaUri)
                    .put("updatedAt", item.updatedAt)
                    .put("error", item.error)
            )
        }
        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_RECORDS, json.toString()).commit()
        ) { "Failed to persist download history" }
    }
}
