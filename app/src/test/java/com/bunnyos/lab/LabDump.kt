package com.bunnyos.friends

import java.io.DataOutputStream
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

class LabDump {
    @Test fun dump() {
        val dir = File("/private/tmp/claude-501/s/416080168204/scratchpad/lab").apply { mkdirs() }
        assumeTrue("scratch dir only exists on the author machine", dir.isDirectory)
        fun save(l: Layer, name: String) {
            DataOutputStream(File(dir, "$name.raw").outputStream().buffered()).use { o ->
                o.writeInt(l.width); o.writeInt(l.height); for (p in l.pixels) o.writeInt(p)
            }
        }
        val colours = mapOf(8 to 0x8E5BE8, 0 to 0xFF5A1F, 1 to 0x86E8CD, 5 to 0xFFD36C)
        for (animal in Animal.entries) for ((i, c) in colours) {
            if (animal != Animal.BUNNY && i != 8) continue
            val f = SignPose.render(animal, c, 416)
            val id = animal.name.lowercase()
            save(f.body, "f_${id}_${i}_a"); save(f.eyes, "f_${id}_${i}_b"); save(f.arm, "f_${id}_${i}_w")
            save(f.pawLeft, "f_${id}_${i}_l"); save(f.pawRight, "f_${id}_${i}_r"); save(f.outline, "amb_$id")
        }
    }
}
