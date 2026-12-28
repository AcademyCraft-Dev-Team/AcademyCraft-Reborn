package org.academy.desktop.platform

import org.academy.api.client.render.gpu.ShaderSource
import org.academy.api.client.render.gpu.ShaderType
import net.minecraft.SharedConstants
import net.minecraft.resources.ResourceLocation
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

object ClasspathShaderSource : ShaderSource {
    /** 指向项目 `src/main/resources`；非空则优先读源文件，配合文件监听实现着色器热重载。 */
    @Volatile
    var sourceDir: Path? = null

    /** `#moj_import` 解析结果缓存；include 变更需重建 [ClasspathShaderSource] 之外由调用方处理。 */
    private val includes = ConcurrentHashMap<ResourceLocation, ShaderSource.CachedIncludeSource>()

    override fun getShader(id: ResourceLocation, type: ShaderType): String? {
        val extension = if (type == ShaderType.VERTEX) ".vsh" else ".fsh"
        return readResource(ResourceLocation.fromNamespaceAndPath(id.namespace, "shaders/${id.path}$extension"))
    }

    override fun getInclude(id: ResourceLocation): ShaderSource.CachedIncludeSource? {
        includes[id]?.let { return it }
        val path = if (id.path.endsWith(".glsl")) id.path else "${id.path}.glsl"
        val source = readResource(ResourceLocation.fromNamespaceAndPath(id.namespace, "shaders/include/$path")) ?: return null
        return includes.computeIfAbsent(id) { ShaderSource.CachedIncludeSource(source) }
    }

    override fun close() {
        includes.clear()
    }

    private fun readResource(location: ResourceLocation): String? {
        readFromSourceDir(location)?.let { return it }
        readFromClasspath(location)?.let { return it }
        return readFromVanillaJar(location)
    }

    private fun readFromSourceDir(location: ResourceLocation): String? {
        val root = sourceDir ?: return null
        val file = root.resolve("assets").resolve(location.namespace).resolve(location.path)
        return if (Files.isRegularFile(file)) Files.readString(file) else null
    }

    private fun readFromClasspath(location: ResourceLocation): String? {
        return ClasspathShaderSource.javaClass
            .getResourceAsStream("/assets/${location.namespace}/${location.path}")
            ?.use { stream -> stream.bufferedReader().readText() }
    }

    private fun readFromVanillaJar(location: ResourceLocation): String? {
        return try {
            val codeSource = SharedConstants::class.java.protectionDomain.codeSource ?: return null
            val locationUrl = codeSource.location
            if (locationUrl.protocol != "file") return null
            val jarFile = File(locationUrl.toURI().path)
            if (!jarFile.isFile) return null
            ZipFile(jarFile).use { zip ->
                val entry = zip.getEntry("assets/${location.namespace}/${location.path}") ?: return null
                zip.getInputStream(entry).use { stream -> stream.bufferedReader().readText() }
            }
        } catch (e: Exception) {
            null
        }
    }
}
