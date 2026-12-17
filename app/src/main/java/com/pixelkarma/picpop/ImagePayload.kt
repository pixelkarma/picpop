package com.pixelkarma.picpop

import java.io.*

/**
 * Only for fresh, single-image encoder output. Camera files must first be
 * decoded to oriented sRGB pixels. Copy image data in bounded chunks.
 */
internal object ImagePayload {
    fun copy(encoded:File,destination:OutputStream) {
        RandomAccessFile(encoded,"r").use { src ->
            val out=DataOutputStream(destination.buffered())
            val buffer=ByteArray(32768)
            fun transfer(count:Long) {
                require(count in 0..(src.length()-src.filePointer))
                var left=count
                while(left>0) {
                    val n=minOf(left,buffer.size.toLong()).toInt()
                    src.readFully(buffer,0,n)
                    out.write(buffer,0,n)
                    left-=n
                }
            }
            val signature=src.readInt()
            src.seek(0)
            when {
                signature==0x89504e47.toInt() -> {
                    transfer(8)
                    do {
                        val size=src.readInt()
                        val type=src.readInt()
                        require(size>=0)
                        // IHDR, PLTE, tRNS, IDAT, IEND. Drop text, times, profiles and EXIF.
                        if (type==0x49484452 || type==0x504c5445 || type==0x74524e53 ||
                            type==0x49444154 || type==0x49454e44) {
                            out.writeInt(size)
                            out.writeInt(type)
                            transfer(size+4L)
                        } else src.seek(src.filePointer+size+4L)
                    } while(type!=0x49454e44)
                }
                signature ushr 16==0xffd8 -> {
                    transfer(2)
                    while(true) {
                        require(src.readUnsignedByte()==255)
                        val marker=src.readUnsignedByte()
                        val size=src.readUnsignedShort()
                        require(size>=2)
                        // No APP segments (including JFIF) or comments.
                        if(marker in 0xe0..0xef || marker==0xfe) src.seek(src.filePointer+size-2)
                        else {
                            out.writeShort(0xff00 or marker)
                            out.writeShort(size)
                            transfer(size-2L)
                        }
                        // Bitmap.compress produces a single baseline scan.
                        if(marker==0xda) {
                            transfer(src.length()-src.filePointer)
                            break
                        }
                    }
                }
                signature==0x52494646 -> {
                    src.seek(8)
                    require(src.readInt()==0x57454250)
                    val chunks=mutableListOf<Pair<Long,Int>>()
                    while(src.filePointer<src.length()) {
                        val pos=src.filePointer
                        val type=src.readInt()
                        val size=Integer.reverseBytes(src.readInt())
                        require(size in 0..(src.length()-src.filePointer))
                        val length=8+size+(size and 1)
                        // VP8X, ALPH, VP8 and VP8L only.
                        if(type==0x56503858 || type==0x414c5048 || type==0x56503820 || type==0x5650384c)
                            chunks.add(pos to length)
                        src.seek(pos+length)
                    }
                    out.writeInt(signature)
                    out.writeInt(Integer.reverseBytes(4+chunks.sumOf { it.second }))
                    out.writeInt(0x57454250)
                    for ((pos,len) in chunks) {
                        src.seek(pos)
                        if(src.readInt()==0x56503858) {
                            src.seek(pos)
                            transfer(8)
                            out.writeByte(src.readUnsignedByte() and 0x10)
                            transfer(len-9L)
                        } else {
                            src.seek(pos)
                            transfer(len.toLong())
                        }
                    }
                }
                else -> error("Unsupported image encoding")
            }
            out.flush()
        }
    }
}
