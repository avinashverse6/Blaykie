package org.blaykie.nativeapp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import org.blaykie.nativeapp.docx.InsertedPicture
import org.blaykie.nativeapp.docx.pictureFile
import org.blaykie.nativeapp.render.MAX_IMAGE_BYTES
import org.blaykie.nativeapp.render.imageSampleSize
import java.io.File
import java.io.InputStream
import java.util.UUID

/** Decode and re-encode a bounded still image. Never copy EXIF, GPS or the original file name. */
internal fun importPicture(source: File, input: InputStream): InsertedPicture {
    val folder = File(source.parentFile, "inserted-images")
    require(folder.isDirectory || folder.mkdir())
    val temp = File.createTempFile("pick-", ".tmp", folder)
    try {
        temp.outputStream().use { output ->
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_IMAGE_BYTES)
                output.write(buffer, 0, count)
            }
        }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(temp.path, opts)
        require(opts.outMimeType in setOf("image/jpeg", "image/png", "image/webp"))
        opts.inSampleSize = requireNotNull(imageSampleSize(opts.outWidth, opts.outHeight, 1400))
        opts.inJustDecodeBounds = false
        val orientation = runCatching { ExifInterface(temp.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val raw = requireNotNull(BitmapFactory.decodeFile(temp.path, opts))
        val transform = Matrix().apply {
            when (orientation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
        }
        val bitmap = try {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, transform, true)
        } catch (e: Throwable) { raw.recycle(); throw e }
        if (raw !== bitmap) raw.recycle()
        try {
            val png = bitmap.hasAlpha() || opts.outMimeType == "image/png"
            val name = UUID.randomUUID().toString().replace("-", "") + if (png) ".png" else ".jpg"
            val result = InsertedPicture(name, bitmap.width, bitmap.height)
            temp.outputStream().use {
                require(bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 94, it))
                it.fd.sync()
            }
            require(temp.length() in 1..MAX_IMAGE_BYTES)
            check(temp.renameTo(pictureFile(source, name)))
            return result
        } finally { bitmap.recycle() }
    } finally { temp.delete() }
}
