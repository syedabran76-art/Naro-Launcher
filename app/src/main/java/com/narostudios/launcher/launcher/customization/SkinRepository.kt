package com.narostudios.launcher.launcher.customization

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.data.db.AccountDao
import com.narostudios.launcher.data.db.AccountEntity
import com.narostudios.launcher.data.db.CapeDao
import com.narostudios.launcher.data.db.CapeEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class SkinRepository(
    private val resolver: ContentResolver,
    private val paths: LauncherPaths,
    private val accounts: AccountDao,
    private val capes: CapeDao,
) {
    val capeList = capes.observeAll()

    private suspend fun readPng(uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw NaroException.Unsupported("Could not open the selected file")
        if (bytes.size > MAX_BYTES) throw NaroException.Unsupported("File is too large for a skin or cape")
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        if (bytes.size < 8 || !bytes.copyOfRange(0, 4).contentEquals(png)) throw NaroException.Unsupported("Only PNG images are accepted")
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth > 1024 || opts.outHeight > 1024) throw NaroException.Unsupported("Image dimensions are too large")
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw NaroException.Unsupported("The image could not be decoded")
    }

    /** Validates, converts legacy 64x32 skins to 64x64, stores it, and links it to the account. */
    suspend fun importSkin(account: AccountEntity, uri: Uri, slimOverride: Boolean?): AccountEntity {
        val src = readPng(uri)
        val kind = SkinValidator.classifySkin(src.width, src.height)
        if (kind == SkinValidator.Kind.INVALID)
            throw NaroException.Unsupported("Skins must be 64×64 (or legacy 64×32). This image is ${src.width}×${src.height}.")
        val bmp = if (kind == SkinValidator.Kind.SKIN_64x32_LEGACY) LegacySkinConverter.convert(src) else src
        val slim = slimOverride ?: SkinValidator.looksSlim { x, y -> (bmp.getPixel(x, y) ushr 24) }
        val out = File(paths.skinsDir, "${account.uuid}.png")
        withContext(Dispatchers.IO) { out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val updated = account.copy(skinPath = out.absolutePath, skinModel = if (slim) "slim" else "classic")
        accounts.upsert(updated)
        return updated
    }

    suspend fun importCape(name: String, uri: Uri): CapeEntity {
        val bmp = readPng(uri)
        if (SkinValidator.classifyCape(bmp.width, bmp.height) == SkinValidator.Kind.INVALID)
            throw NaroException.Unsupported("Capes must be 64×32 or 22×17 (or a whole multiple). This image is ${bmp.width}×${bmp.height}.")
        val id = UUID.randomUUID().toString()
        val out = File(paths.capesDir, "$id.png")
        withContext(Dispatchers.IO) { out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return CapeEntity(id, name.ifBlank { "Cape" }.take(40), out.absolutePath).also { capes.upsert(it) }
    }

    suspend fun deleteCape(c: CapeEntity) { File(c.path).delete(); capes.delete(c.id) }

    private companion object { const val MAX_BYTES = 2 * 1024 * 1024 }
}

/** Converts the pre-1.8 64x32 layout to 64x64 by mirroring the right arm/leg onto the (missing) left ones. */
object LegacySkinConverter {
    fun convert(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        for (y in 0 until 32) for (x in 0 until 64) out.setPixel(x, y, src.getPixel(x, y))
        mirrorLimb(out, 0, 16, 16, 48)     // right leg -> left leg
        mirrorLimb(out, 40, 16, 32, 48)    // right arm -> left arm
        return out
    }

    /** A limb block is 16x16: top(4,0) bottom(8,0) right(0,4) front(4,4) left(8,4) back(12,4). */
    private fun mirrorLimb(b: Bitmap, sx: Int, sy: Int, dx: Int, dy: Int) {
        fun face(fx: Int, fy: Int, w: Int, h: Int, tx: Int, ty: Int) {
            for (y in 0 until h) for (x in 0 until w) b.setPixel(dx + tx + (w - 1 - x), dy + ty + y, b.getPixel(sx + fx + x, sy + fy + y))
        }
        face(4, 0, 4, 4, 4, 0)      // top, flipped
        face(8, 0, 4, 4, 8, 0)      // bottom, flipped
        face(0, 4, 4, 12, 8, 4)     // right face becomes left face
        face(4, 4, 4, 12, 4, 4)     // front, flipped
        face(8, 4, 4, 12, 0, 4)     // left face becomes right face
        face(12, 4, 4, 12, 12, 4)   // back, flipped
    }
}
