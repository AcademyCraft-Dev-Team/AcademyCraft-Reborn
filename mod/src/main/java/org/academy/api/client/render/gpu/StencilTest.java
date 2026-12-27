package org.academy.api.client.render.gpu;

public record StencilTest(StencilPerFaceTest operations, int readMask, int writeMask, int reference) {}
