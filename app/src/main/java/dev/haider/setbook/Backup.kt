package dev.haider.setbook

import java.io.*
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import java.nio.ByteBuffer
import java.util.UUID
import org.json.JSONObject

// Each record is authenticated separately so a long photo history never needs
// to be buffered in memory. The authenticated manifest fixes record order/count.
object Backup {
    private const val MAGIC=0x53425431
    private const val MAX_JOURNAL=32*1024*1024
    private const val MAX_PHOTO=8*1024*1024
    private fun key(password:String,salt:ByteArray):SecretKeySpec {
        val spec=PBEKeySpec(password.toCharArray(),salt,210000,256)
        return try {SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES")}
        finally {spec.clearPassword()}
    }
    private fun crypt(key:SecretKeySpec,index:Int,mode:Int,data:ByteArray):ByteArray {
        val nonce=ByteBuffer.allocate(12).putInt(MAGIC).putLong(index.toLong()).array()
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode,key,GCMParameterSpec(128,nonce))
            doFinal(data)
        }
    }
    fun export(book:Book,dir:File,password:String,output:OutputStream) {
        val salt=ByteArray(24).also {SecureRandom().nextBytes(it)}
        val key=key(password,salt)
        val stream=DataOutputStream(output)
        stream.writeInt(MAGIC);stream.write(salt)
        fun write(index:Int,raw:ByteArray,limit:Int) {
            require(raw.size in 1..limit)
            val data=crypt(key,index,Cipher.ENCRYPT_MODE,raw)
            stream.writeInt(data.size);stream.write(data)
        }
        write(0,book.snapshot().toString().toByteArray(),MAX_JOURNAL)
        book.photos().sorted().forEachIndexed {i,name->
            require(photoName.matches(name))
            write(i+1,File(dir,name).readBytes(),MAX_PHOTO)
        }
        stream.flush()
    }
    fun restore(dir:File,password:String,input:InputStream):Book {
        val stream=DataInputStream(input)
        require(stream.readInt()==MAGIC)
        val key=key(password,ByteArray(24).also(stream::readFully))
        fun read(index:Int,limit:Int):ByteArray {
            val n=stream.readInt()
            require(n in 17..limit+16)
            return crypt(key,index,Cipher.DECRYPT_MODE,ByteArray(n).also(stream::readFully))
        }
        val book=JSONObject(String(read(0,MAX_JOURNAL),Charsets.UTF_8)).snapshot()
        val staged=mutableMapOf<String,String>()
        try {
            book.photos().sorted().forEachIndexed {i,name->
                val bytes=read(i+1,MAX_PHOTO)
                val new="${UUID.randomUUID()}.jpg"
                staged[name]=new
                File(dir,new).writeBytes(bytes)
            }
            require(stream.read()==-1)
            return book.copy(entries=book.entries.mapValues { (_,e)->e.copy(pictures=e.pictures.map {staged[it] ?: ""}) })
        } catch(e:Exception) {
            staged.values.forEach { File(dir,it).delete() }
            throw e
        }
    }
}
