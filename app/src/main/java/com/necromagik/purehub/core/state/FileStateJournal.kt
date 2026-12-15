package com.necromagik.purehub.core.state

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Use a private, non-backed-up app directory. Fail closed on invalid or unreadable records. */
internal class FileStateJournal(private val file: File) : StateJournal {
    override fun load(): StateRecord? {
        if (Files.notExists(file.toPath())) return null
        return DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
            require(input.readInt() == 0x50534831) { "Unknown journal format" }
            val count = input.readInt(); require(count in 1..64)
            val attempted = input.readInt(); require(attempted in 0..count)
            val applied = input.readBoolean(); require(!applied || attempted == count)
            fun nullable(): String? = if (input.readBoolean()) input.readUTF() else null
            val changes = List(count) { StateChange(input.readUTF(), nullable(), nullable()) }
            require(changes.map { it.key }.distinct().size == count && input.read() == -1)
            StateRecord(changes, attempted, applied)
        }
    }
    override fun save(record: StateRecord) {
        val parent = file.absoluteFile.parentFile ?: error("Missing parent")
        Files.createDirectories(parent.toPath())
        val temp = Files.createTempFile(parent.toPath(), "state-", ".tmp")
        try {
            FileOutputStream(temp.toFile()).use { stream ->
                val out = DataOutputStream(BufferedOutputStream(stream))
                out.writeInt(0x50534831); out.writeInt(record.changes.size)
                out.writeInt(record.attempted); out.writeBoolean(record.applied)
                fun nullable(value: String?) { out.writeBoolean(value != null); if (value != null) out.writeUTF(value) }
                for (change in record.changes) { out.writeUTF(change.key); nullable(change.before); nullable(change.after) }
                out.flush(); stream.fd.sync()
            }
            Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temp) }
    }
    override fun clear() { Files.deleteIfExists(file.toPath()) }
}
