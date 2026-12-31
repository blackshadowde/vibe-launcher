// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.xml.parsers.DocumentBuilderFactory

enum class Protocol(
    val label: String,
    val port: Int,
) {
    Smb("Windows share", 445),
    Sftp("SFTP", 22),
    Ftp("FTP", 21),
    Ftps("FTP, encrypted", 21),
    WebDav("WebDAV", 443),
}

/** A folder on another computer. [secret] is the password as the key store of the phone has locked it. */
data class Server(
    val id: String,
    val name: String,
    val kind: Protocol,
    val host: String,
    val port: Int,
    val user: String,
    val secret: String,
    val path: String,
    /** WebDAV without encryption, which some boxes at home still need. */
    val plain: Boolean = false,
    /** What an SFTP server showed the first time. Another one later is a warning. */
    val known: String = "",
)

fun List<Server>.written(): String =
    JSONArray(map { JSONObject().put("id", it.id).put("name", it.name).put("kind", it.kind.name).put("host", it.host).put("port", it.port).put("user", it.user).put("secret", it.secret).put("path", it.path).put("plain", it.plain).put("known", it.known) }).toString()

fun readServers(text: String): List<Server> =
    runCatching {
        val all = JSONArray(text)
        List(all.length()) { i ->
            val s = all.getJSONObject(i)
            Server(s.getString("id"), s.getString("name"), Protocol.valueOf(s.getString("kind")), s.getString("host"), s.getInt("port"), s.getString("user"), s.getString("secret"), s.getString("path"), s.optBoolean("plain"), s.optString("known"))
        }
    }.getOrDefault(emptyList())

/** Passwords are only kept locked, with a key that never leaves the phone. */
object Secrets {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("servers", null) as? SecretKey)?.let { return it }
        return KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(KeyGenParameterSpec.Builder("servers", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()) }
            .generateKey()
    }

    fun lock(text: String): String {
        if (text.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun open(text: String): String {
        if (text.isEmpty()) return ""
        val all = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12)) }
        return String(cipher.doFinal(all, 12, all.size - 12))
    }
}

/** What can be done with a folder on another computer. Every call blocks. Paths begin with "/". */
interface Remote : AutoCloseable {
    fun list(path: String): List<Item>

    fun read(
        path: String,
        to: OutputStream,
    )

    fun write(
        path: String,
        from: InputStream,
        size: Long,
    )

    fun folder(path: String)

    fun rename(
        from: String,
        to: String,
    )

    fun delete(item: Item)
}

fun String.child(name: String) = trimEnd('/') + "/" + name

/** Connects. The password is given in the clear; [onKnown] hears which key an SFTP server has. */
fun Server.connect(
    password: String,
    onKnown: (String) -> Unit = {},
): Remote =
    when (kind) {
        Protocol.Smb -> SmbRemote(this, password)
        Protocol.Sftp -> SftpRemote(this, password, onKnown)
        Protocol.Ftp -> FtpRemote(this, password, FTPClient())
        Protocol.Ftps -> FtpRemote(this, password, FTPSClient())
        Protocol.WebDav -> DavRemote(this, password)
    }

private class FtpRemote(
    server: Server,
    password: String,
    private val ftp: FTPClient,
) : Remote {
    init {
        ftp.controlEncoding = "UTF-8"
        ftp.connectTimeout = 12_000
        ftp.connect(server.host, server.port)
        if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw IOException("The server doesn't answer as it should")
        ftp.soTimeout = 30_000
        if (!ftp.login(server.user.ifEmpty { "anonymous" }, password.ifEmpty { if (server.user.isEmpty()) "guest" else "" })) throw IOException("The name or the password is wrong")
        if (ftp is FTPSClient) {
            ftp.execPBSZ(0)
            ftp.execPROT("P")
        }
        ftp.enterLocalPassiveMode()
        ftp.setFileType(FTP.BINARY_FILE_TYPE)
        ftp.setControlKeepAliveTimeout(java.time.Duration.ofSeconds(20))
    }

    private fun ok(done: Boolean) {
        if (!done) throw IOException(ftp.replyString?.trim()?.substringAfter(' ')?.ifEmpty { null } ?: "The server refused")
    }

    override fun list(path: String): List<Item> {
        val all = ftp.listFiles(path) ?: emptyArray()
        if (all.isEmpty()) ok(FTPReply.isPositiveCompletion(ftp.replyCode))
        return all.filterNotNull().filter { it.name != "." && it.name != ".." }.map { Item(path.child(it.name), it.name, it.isDirectory, it.size.coerceAtLeast(0), (it.timestamp?.timeInMillis ?: 0) / 1000) }
    }

    override fun read(
        path: String,
        to: OutputStream,
    ) = ok(ftp.retrieveFile(path, to))

    override fun write(
        path: String,
        from: InputStream,
        size: Long,
    ) = ok(ftp.storeFile(path, from))

    override fun folder(path: String) = ok(ftp.makeDirectory(path))

    override fun rename(
        from: String,
        to: String,
    ) = ok(ftp.rename(from, to))

    override fun delete(item: Item) {
        if (item.dir) {
            list(item.path).forEach { delete(it) }
            ok(ftp.removeDirectory(item.path))
        } else {
            ok(ftp.deleteFile(item.path))
        }
    }

    override fun close() {
        runCatching { ftp.logout() }
        runCatching { ftp.disconnect() }
    }
}

/** Another computer answers under the address of a known one. */
class StrangeServer : IOException("This server isn't the one it was before. Someone may be listening in, or it was set up anew.")

private class SftpRemote(
    server: Server,
    password: String,
    onKnown: (String) -> Unit,
) : Remote {
    private val session: Session = JSch().getSession(server.user, server.host, server.port)
    private val sftp: ChannelSftp

    init {
        try {
            session.setPassword(password)
            session.setConfig(Properties().apply { put("StrictHostKeyChecking", "no"); put("PreferredAuthentications", "password,keyboard-interactive") })
            session.connect(12_000)
            val print = session.hostKey.run { "$type ${getFingerPrint(JSch())}" }
            if (server.known.isEmpty()) onKnown(print) else if (server.known != print) throw StrangeServer()
            sftp = session.openChannel("sftp") as ChannelSftp
            sftp.connect(12_000)
        } catch (e: Exception) {
            session.disconnect()
            throw if (e.message?.contains("Auth fail") == true || e.message?.contains("Auth cancel") == true) IOException("The name or the password is wrong") else e
        }
    }

    override fun list(path: String): List<Item> =
        sftp.ls(quoted(path)).filter { it.filename != "." && it.filename != ".." }.map {
            // A link is what it leads to.
            val about = if (it.attrs.isLink) runCatching { sftp.stat(quoted(path.child(it.filename))) }.getOrDefault(it.attrs) else it.attrs
            Item(path.child(it.filename), it.filename, about.isDir, if (about.isDir) 0 else about.size, about.mTime.toLong())
        }

    /** The library takes these signs for patterns. */
    private fun quoted(path: String) = path.replace(Regex("[\\\\*?]")) { "\\" + it.value }

    override fun read(
        path: String,
        to: OutputStream,
    ) = sftp.get(quoted(path), to)

    override fun write(
        path: String,
        from: InputStream,
        size: Long,
    ) = sftp.put(from, quoted(path))

    override fun folder(path: String) = sftp.mkdir(quoted(path))

    override fun rename(
        from: String,
        to: String,
    ) = sftp.rename(quoted(from), quoted(to))

    override fun delete(item: Item) {
        if (item.dir) {
            list(item.path).forEach { delete(it) }
            sftp.rmdir(quoted(item.path))
        } else {
            sftp.rm(quoted(item.path))
        }
    }

    override fun close() {
        sftp.disconnect()
        session.disconnect()
    }
}

private class SmbRemote(
    server: Server,
    password: String,
) : Remote {
    private val base = "smb://${server.host}:${server.port}"
    private val context: CIFSContext

    init {
        val how = Properties()
        how["jcifs.smb.client.minVersion"] = "SMB202"
        how["jcifs.smb.client.maxVersion"] = "SMB311"
        how["jcifs.smb.client.responseTimeout"] = "20000"
        how["jcifs.smb.client.connTimeout"] = "12000"
        how["jcifs.smb.client.dfs.disabled"] = "true"
        how["jcifs.resolveOrder"] = "DNS"
        val bare = BaseContext(PropertyConfiguration(how))
        val domain = server.user.substringBefore('\\', "")
        context = if (server.user.isEmpty()) bare.withGuestCrendentials() else bare.withCredentials(NtlmPasswordAuthenticator(domain, server.user.substringAfter('\\'), password))
    }

    private fun at(
        path: String,
        dir: Boolean = false,
    ) = SmbFile(base + path.trimEnd('/') + if (dir || path == "/") "/" else "", context)

    override fun list(path: String): List<Item> =
        at(path, true).use { folder ->
            folder.listFiles().map { f ->
                val name = f.name.trimEnd('/')
                Item(path.child(name), name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified() / 1000)
            }.filter { !(path == "/" && it.name.endsWith("$")) }
        }

    override fun read(
        path: String,
        to: OutputStream,
    ) {
        at(path).use { f -> f.inputStream.use { it.copyTo(to, 1 shl 18) } }
    }

    override fun write(
        path: String,
        from: InputStream,
        size: Long,
    ) {
        at(path).use { f -> f.outputStream.use { from.copyTo(it, 1 shl 18) } }
    }

    override fun folder(path: String) = at(path, true).use { it.mkdir() }

    override fun rename(
        from: String,
        to: String,
    ) = at(from).use { a -> at(to).use { b -> a.renameTo(b) } }

    override fun delete(item: Item) = at(item.path, item.dir).use { it.delete() }

    override fun close() {
        context.close()
    }
}

private class DavRemote(
    server: Server,
    password: String,
) : Remote {
    private val client = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    private val base: HttpUrl = "${if (server.plain) "http" else "https"}://${server.host}:${server.port}/".toHttpUrl()
    private val pass = if (server.user.isEmpty()) null else Credentials.basic(server.user, password, Charsets.UTF_8)

    private fun url(
        path: String,
        dir: Boolean = false,
    ): HttpUrl = base.newBuilder().apply { path.split('/').filter { it.isNotEmpty() }.forEach { addPathSegment(it) }; if (dir) addPathSegment("") }.build()

    private fun ask(
        what: String,
        url: HttpUrl,
        body: RequestBody? = null,
        vararg heads: Pair<String, String>,
    ): Response {
        val request = Request.Builder().url(url).method(what, body).apply { pass?.let { header("Authorization", it) }; heads.forEach { (k, v) -> header(k, v) } }.build()
        val answer = client.newCall(request).execute()
        if (answer.isSuccessful) return answer
        answer.close()
        throw IOException(
            when (answer.code) {
                401, 403 -> "The name or the password is wrong, or this folder isn't open to you"
                404 -> "It is no longer there"
                405, 409 -> "The server doesn't allow this here"
                507 -> "The server is full"
                else -> "The server answered with ${answer.code}"
            },
        )
    }

    override fun list(path: String): List<Item> {
        val wish = """<?xml version="1.0"?><propfind xmlns="DAV:"><prop><resourcetype/><getcontentlength/><getlastmodified/></prop></propfind>"""
        val text = ask("PROPFIND", url(path, true), wish.toRequestBody(null), "Depth" to "1", "Content-Type" to "application/xml").use { it.body?.bytes() ?: ByteArray(0) }
        return davItems(text, base, path)
    }

    override fun read(
        path: String,
        to: OutputStream,
    ) {
        ask("GET", url(path)).use { it.body?.byteStream()?.copyTo(to, 1 shl 17) }
    }

    override fun write(
        path: String,
        from: InputStream,
        size: Long,
    ) = ask(
        "PUT",
        url(path),
        object : RequestBody() {
            override fun contentType(): MediaType? = null

            override fun contentLength() = size

            override fun isOneShot() = true

            override fun writeTo(sink: BufferedSink) {
                from.copyTo(sink.outputStream(), 1 shl 17)
            }
        },
    ).close()

    override fun folder(path: String) = ask("MKCOL", url(path, true)).close()

    override fun rename(
        from: String,
        to: String,
    ) = ask("MOVE", url(from), null, "Destination" to url(to).toString(), "Overwrite" to "F").close()

    override fun delete(item: Item) = ask("DELETE", url(item.path, item.dir)).close()

    override fun close() {
        client.connectionPool.evictAll()
    }
}

/** What a WebDAV server says is in a folder. The folder itself is in its own list and is left out. */
fun davItems(
    xml: ByteArray,
    base: HttpUrl,
    path: String,
): List<Item> {
    // Nothing outside of the answer is ever read.
    val root = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }.newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) } }.parse(xml.inputStream()).documentElement
    val own = path.split('/').filter { it.isNotEmpty() }
    val all = root.getElementsByTagNameNS("DAV:", "response")
    return (0 until all.length).mapNotNull { i ->
        val one = all.item(i) as Element
        fun said(tag: String) = one.getElementsByTagNameNS("DAV:", tag).let { if (it.length > 0) it.item(0).textContent.trim() else "" }
        val parts = base.resolve(said("href"))?.pathSegments?.filter { it.isNotEmpty() } ?: return@mapNotNull null
        if (parts == own || parts.isEmpty()) return@mapNotNull null
        val dir = one.getElementsByTagNameNS("DAV:", "collection").length > 0
        val at = runCatching { ZonedDateTime.parse(said("getlastmodified"), DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond() }.getOrDefault(0)
        Item(path.child(parts.last()), parts.last(), dir, said("getcontentlength").toLongOrNull() ?: 0, at)
    }
}

/** Everything below, folders before what is in them. */
fun Remote.walk(item: Item): List<Item> = if (item.dir) listOf(item) + list(item.path).flatMap { walk(it) } else listOf(item)

/** Counts what goes through, and stops when it should. */
class Counted(
    private val to: OutputStream,
    private val onBytes: (Int) -> Unit,
) : OutputStream() {
    override fun write(b: Int) {
        to.write(b)
        onBytes(1)
    }

    override fun write(
        b: ByteArray,
        off: Int,
        len: Int,
    ) {
        to.write(b, off, len)
        onBytes(len)
    }

    override fun flush() = to.flush()

    override fun close() = to.close()
}

class CountedInput(
    private val from: InputStream,
    private val onBytes: (Int) -> Unit,
) : InputStream() {
    override fun read(): Int = from.read().also { if (it >= 0) onBytes(1) }

    override fun read(
        b: ByteArray,
        off: Int,
        len: Int,
    ): Int = from.read(b, off, len).also { if (it > 0) onBytes(it) }

    override fun close() = from.close()
}

/** Brings [items] into [folder]. Returns where they are. */
fun Remote.download(
    items: List<Item>,
    folder: File,
    stopped: () -> Boolean,
    tell: (Long, Long, String) -> Unit,
): List<String> {
    val all = items.map { it to walk(it) }
    val total = all.sumOf { (_, inside) -> inside.sumOf { it.size } }
    var done = 0L
    return all.map { (item, inside) ->
        val top = freeName(File(folder, item.name))
        for (one in inside) {
            val to = File(top.path + one.path.removePrefix(item.path))
            if (one.dir) {
                to.mkdirs()
                continue
            }
            to.parentFile?.mkdirs()
            val half = File(to.path + ".part")
            try {
                Counted(half.outputStream()) {
                    if (stopped()) throw IOException("Stopped")
                    done += it
                    tell(done, total, one.name)
                }.use { read(one.path, it) }
                if (!half.renameTo(to)) throw IOException("${one.name} couldn't be saved")
                if (one.modified > 0) to.setLastModified(one.modified * 1000)
            } finally {
                half.delete()
            }
        }
        top.path
    }
}

/** Puts [files] into the folder [path] over there. Names that are taken get a number. */
fun Remote.upload(
    files: List<File>,
    path: String,
    stopped: () -> Boolean,
    tell: (Long, Long, String) -> Unit,
) {
    val taken = list(path).map { it.name.lowercase() }.toHashSet()
    val total = files.sumOf { f -> f.walk().filter { it.isFile }.sumOf { it.length() } }
    var done = 0L
    for (file in files) {
        val end = if (file.isDirectory || '.' !in file.name.drop(1)) "" else "." + file.name.substringAfterLast('.')
        val stem = file.name.removeSuffix(end)
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) file.name else "$stem ($it)$end" }.first { it.lowercase() !in taken }
        taken += name.lowercase()
        for (one in file.walk()) {
            val to = path.child(name) + one.path.removePrefix(file.path)
            if (one.isDirectory) {
                folder(to)
                continue
            }
            CountedInput(one.inputStream()) {
                if (stopped()) throw IOException("Stopped")
                done += it
                tell(done, total, one.name)
            }.use { write(to, it, one.length()) }
        }
    }
}
