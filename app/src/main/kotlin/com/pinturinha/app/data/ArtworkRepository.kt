package com.pinturinha.app.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Contract for exporting finished toddler masterpieces and preserving session drafts.
 */
interface ArtworkRepository {
  suspend fun saveToGallery(bitmap: Bitmap): Result<String>
  suspend fun saveDraft(bitmap: Bitmap?)
  suspend fun loadDraft(): Bitmap?
}

/**
 * Modern scoped-storage implementation saving PNG artwork to `Pictures/Pinturinha`
 * via [MediaStore] without needing runtime storage permissions on Android 10+.
 */
class MediaStoreArtworkRepository(
  private val appContext: Context,
) : ArtworkRepository {

  companion object {
    private const val ALBUM_NAME = "Pinturinha"
    private const val DRAFT_FILE_NAME = "current_draft.png"
  }

  private val draftFile: File
    get() = File(appContext.cacheDir, DRAFT_FILE_NAME)

  override suspend fun saveToGallery(bitmap: Bitmap): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
      val fileName = "Pinturinha_$timestamp.png"

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
          put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
          put(MediaStore.Images.Media.MIME_TYPE, "image/png")
          put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME")
          put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = appContext.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
          ?: error("Failed to create MediaStore entry")

        try {
          resolver.openOutputStream(uri)?.use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
              "PNG compression failed"
            }
          } ?: error("Failed to open output stream")

          values.clear()
          values.put(MediaStore.Images.Media.IS_PENDING, 0)
          resolver.update(uri, values, null, null)
          fileName
        } catch (t: Throwable) {
          resolver.delete(uri, null, null)
          throw t
        }
      } else {
        // Fallback for Android 8.0-9.0 (API 26-28) into app-owned Pictures directory (no runtime prompt needed)
        val picturesDir = File(
          appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: appContext.filesDir,
          ALBUM_NAME,
        ).apply { mkdirs() }
        val outFile = File(picturesDir, fileName)
        FileOutputStream(outFile).use { stream ->
          check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
            "PNG compression failed"
          }
        }
        outFile.absolutePath
      }
    }
  }

  override suspend fun saveDraft(bitmap: Bitmap?) = withContext(Dispatchers.IO) {
    runCatching {
      val target = draftFile
      if (bitmap == null) {
        if (target.exists()) target.delete()
        return@runCatching
      }
      val tmp = File(appContext.cacheDir, "$DRAFT_FILE_NAME.tmp")
      FileOutputStream(tmp).use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
      }
      if (target.exists()) target.delete()
      tmp.renameTo(target)
    }
    Unit
  }

  override suspend fun loadDraft(): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
      val file = draftFile
      if (!file.exists()) return@runCatching null
      BitmapFactory.decodeFile(file.absolutePath)
    }.getOrNull()
  }
}
