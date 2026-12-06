package com.gameforge.editor

import com.android.apksig.ApkSigner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object ApkTool {
    const val OLD = "com.gameforge.player"
    private val SIG = Regex("META-INF/(MANIFEST\\.MF|.*\\.(SF|RSA|DSA|EC))", RegexOption.IGNORE_CASE)
    private val MEDIA = Regex(".*\\.(png|jpe?g|webp|gif|mp3|ogg|m4a|mp4|webm|woff2?|zip|gz|br|bin|data|wasm)$", RegexOption.IGNORE_CASE)
    private val PASS = "gameforge".toCharArray()

    private class Counting(val o: OutputStream) : OutputStream() {
        var n = 0L
        override fun write(b: Int) { o.write(b); n++ }
        override fun write(b: ByteArray, off: Int, len: Int) { o.write(b, off, len); n += len }
        override fun flush() = o.flush()
        override fun close() = o.close()
    }

    /** Template APK + game (zip or single html) -> unsigned APK. Streams, so big games are fine. */
    fun buildGame(tpl: File, dst: File, manifest: (ByteArray) -> ByteArray, game: File, isZip: Boolean, prefix: String) {
        val cos = Counting(dst.outputStream().buffered(1 shl 16))
        ZipOutputStream(cos).use { zo ->
            ZipFile(tpl).use { z ->
                for (e in z.entries()) {
                    if (e.isDirectory || SIG.matches(e.name) || e.name.startsWith("assets/game/")) continue
                    if (e.name == "AndroidManifest.xml") put(zo, e.name, manifest(z.getInputStream(e).readBytes()))
                    else copy(zo, cos, z, e, e.name, false)
                }
            }
            if (!isZip) put(zo, "assets/game/index.html", game.readBytes())
            else ZipFile(game).use { g ->
                val seen = HashSet<String>()
                for (e in g.entries()) {
                    if (e.isDirectory || !e.name.startsWith(prefix) || e.name.contains("__MACOSX") || e.name.endsWith(".DS_Store")) continue
                    var rel = e.name.removePrefix(prefix)
                    if (rel.equals("index.html", true)) rel = "index.html"
                    if (rel.isEmpty() || !seen.add(rel)) continue
                    copy(zo, cos, g, e, "assets/game/$rel", MEDIA.matches(rel))
                }
            }
        }
    }

    private fun put(zo: ZipOutputStream, name: String, d: ByteArray) {
        zo.putNextEntry(ZipEntry(name)); zo.write(d); zo.closeEntry()
    }

    private fun copy(zo: ZipOutputStream, cos: Counting, z: ZipFile, e: ZipEntry, name: String, forceStored: Boolean) {
        val ne = ZipEntry(name)
        if (e.method == ZipEntry.STORED || (forceStored && e.size >= 0 && e.crc >= 0)) {
            ne.method = ZipEntry.STORED; ne.size = e.size; ne.compressedSize = e.size; ne.crc = e.crc
            val al = if (name.endsWith(".so")) 4096 else 4
            val pad = ((al - ((cos.n + 30 + name.toByteArray().size) % al)) % al).toInt()
            if (pad > 0) ne.extra = ByteArray(pad)
        }
        zo.putNextEntry(ne); z.getInputStream(e).use { it.copyTo(zo) }; zo.closeEntry()
    }

    /** Change package name + app label inside the binary manifest. */
    fun patchManifest(b: ByteArray, pkg: String, label: String): ByteArray = Axml.patch(b) { s ->
        when {
            s == OLD -> pkg
            s == "Game" -> label
            s.startsWith("$OLD.") -> {
                val r = s.substring(OLD.length + 1)
                // keep class names (e.g. PlayerActivity); rename authorities/permissions
                if (r.isNotEmpty() && r[0].isUpperCase() && r.any { it.isLowerCase() }) s else "$pkg.$r"
            }
            else -> s
        }
    }

    fun sign(unsigned: File, out: File, keystore: InputStream) {
        val ks = KeyStore.getInstance("PKCS12"); ks.load(keystore, PASS)
        val alias = ks.aliases().nextElement()
        val pk = ks.getKey(alias, PASS) as PrivateKey
        val cert = ks.getCertificate(alias) as X509Certificate
        val cfg = ApkSigner.SignerConfig.Builder("gf", pk, listOf(cert)).build()
        out.parentFile?.mkdirs(); out.delete()
        ApkSigner.Builder(listOf(cfg)).setInputApk(unsigned).setOutputApk(out)
            .setMinSdkVersion(24).setV1SigningEnabled(true).setV2SigningEnabled(true).build().sign()
    }
}

/** Minimal Android binary-XML string-pool rewriter. */
object Axml {
    fun patch(b: ByteArray, f: (String) -> String): ByteArray {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        val pool = 8
        if (bb.getShort(pool).toInt() != 1) return b
        val hdr = bb.getShort(pool + 2).toInt() and 0xffff
        val size = bb.getInt(pool + 4)
        val n = bb.getInt(pool + 8); val styles = bb.getInt(pool + 12)
        val flags = bb.getInt(pool + 16); val sStart = bb.getInt(pool + 20)
        if (styles != 0) return b
        val utf8 = flags and 0x100 != 0
        val strs = ArrayList<String>()
        for (i in 0 until n) {
            var p = pool + sStart + bb.getInt(pool + hdr + 4 * i)
            if (utf8) {
                if (b[p++].toInt() and 0x80 != 0) p++
                var bl = b[p++].toInt() and 0xff
                if (bl and 0x80 != 0) bl = ((bl and 0x7f) shl 8) or (b[p++].toInt() and 0xff)
                strs += String(b, p, bl, Charsets.UTF_8)
            } else {
                var l = bb.getShort(p).toInt() and 0xffff; p += 2
                if (l and 0x8000 != 0) { l = ((l and 0x7fff) shl 16) or (bb.getShort(p).toInt() and 0xffff); p += 2 }
                strs += String(b, p, l * 2, Charsets.UTF_16LE)
            }
        }
        val data = ByteArrayOutputStream(); val offs = IntArray(n)
        fun w16(v: Int) { data.write(v and 0xff); data.write((v shr 8) and 0xff) }
        fun w8len(v: Int) { if (v > 0x7f) { data.write((v shr 8) or 0x80); data.write(v and 0xff) } else data.write(v) }
        strs.forEachIndexed { i, s0 ->
            val s = f(s0); offs[i] = data.size()
            if (utf8) { val u = s.toByteArray(Charsets.UTF_8); w8len(s.length); w8len(u.size); data.write(u); data.write(0) }
            else { val l = s.length; if (l > 0x7fff) { w16((l shr 16) or 0x8000); w16(l and 0xffff) } else w16(l); data.write(s.toByteArray(Charsets.UTF_16LE)); w16(0) }
        }
        while (data.size() % 4 != 0) data.write(0)
        val newStart = hdr + 4 * n
        val newSize = newStart + data.size()
        val tail = b.size - pool - size
        val out = ByteBuffer.allocate(pool + newSize + tail).order(ByteOrder.LITTLE_ENDIAN)
        out.put(b, 0, pool + hdr)
        out.putInt(pool + 4, newSize); out.putInt(pool + 20, newStart); out.putInt(pool + 24, 0)
        out.position(pool + hdr)
        for (o in offs) out.putInt(o)
        out.put(data.toByteArray())
        out.put(b, pool + size, tail)
        out.putInt(4, out.capacity())
        return out.array()
    }
}
