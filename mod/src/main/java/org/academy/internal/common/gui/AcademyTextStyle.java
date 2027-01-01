package org.academy.internal.common.gui;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import org.academy.AcademyCraft;

public final class AcademyTextStyle {
    public static final FontDescription.Resource FONT = new FontDescription.Resource(AcademyCraft.academy("ui_text"));

    private AcademyTextStyle() {
    }

    public static MutableComponent apply(Component text) {
        return text.copy().withStyle(style -> style.withFont(FONT));
    }
}
