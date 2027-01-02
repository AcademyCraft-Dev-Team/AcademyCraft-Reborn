package org.academy.api.client.gui.render

import net.minecraft.resources.ResourceLocation
import org.academy.api.client.gui.environment.DynamicUiTextures
import org.academy.api.client.gui.environment.ResolvedTexture
import org.academy.api.client.gui.environment.UiEnvironment
import org.academy.api.client.gui.frame.UiFrame
import org.academy.api.client.gui.texture.IdentifierTextureSource
import org.academy.api.client.render.gpu.GpuTextureView
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UiEnvironmentTest {
    private class Host : UiEnvironment by UiEnvironment.get() {
        override val dynamicTextures = DynamicUiTextures()
        val view = fakeBinding<GpuTextureView>()
        var loads = 0

        override fun loadTexture(identifier: ResourceLocation): GpuTextureView {
            loads++
            return view
        }
    }

    @Test
    fun `a live device has one owner and a failed scope restores the previous environment`() {
        val previous = UiEnvironment.get()
        val a = Host()
        val b = Host()
        val first = UiEnvironment.bind(a)
        val failure = assertThrows<IllegalArgumentException> {
            first.use {
                UiEnvironment.set(a)
                assertThrows<IllegalStateException> { UiEnvironment.set(b) }
                assertThrows<IllegalStateException> { UiEnvironment.bind(a) }
                assertSame(a, UiEnvironment.get())
                throw IllegalArgumentException("draw")
            }
        }
        assertEquals("draw", failure.message)
        assertSame(previous, UiEnvironment.get())
        UiEnvironment.bind(b).use {
            first.close()
            assertSame(b, UiEnvironment.get())
        }
        assertSame(previous, UiEnvironment.get())
    }

    @Test
    fun `identifier lookups follow the current environment but explicit sources never cross devices`() {
        val a = Host()
        val b = Host()
        val id = ResourceLocation.fromNamespaceAndPath("academy", "icon")
        val shared = IdentifierTextureSource(id)
        val pinned = IdentifierTextureSource(id, a)
        UiEnvironment.bind(a).use {
            repeat(2) { assertSame(a.view, shared.getTextureView()) }
            assertTrue(shared.isCurrent(a.view))
            assertSame(a.view, pinned.getTextureView())
            assertEquals(2, a.loads)
        }
        UiEnvironment.bind(b).use {
            assertFalse(shared.isCurrent(a.view))
            assertFalse(pinned.isCurrent(a.view))
            assertNull(pinned.getTextureView())
            assertSame(b.view, shared.getTextureView())
            assertTrue(shared.isCurrent(b.view))
            assertFalse(shared.isCurrent(a.view))
            assertEquals(1, b.loads)
        }
        UiEnvironment.bind(a).use {
            assertFalse(shared.isCurrent(b.view))
            assertSame(a.view, shared.getTextureView())
            assertSame(a.view, pinned.getTextureView())
        }
    }

    @Test
    fun `closing dynamic textures drains both published and staged owners after a failure`() {
        val id = ResourceLocation.fromNamespaceAndPath("academy", "test")
        val log = mutableListOf<String>()
        val textures = DynamicUiTextures { it.close() }
        val binding = ResolvedTexture(fakeBinding(), fakeBinding())
        textures.stage(id, binding) { log += "published" }
        UiFrame.onFrame()
        textures.stage(id, binding) { log += "staged"; error("staged") }
        assertEquals("staged", assertThrows<IllegalStateException> { textures.close() }.message)
        assertNull(textures[id])
        textures.close()
        assertEquals(listOf("staged", "published"), log)
    }
}
