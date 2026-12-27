package org.academy.api.client.render.gpu;

public record StencilPerFaceTest(StencilOperation fail, StencilOperation depthFail, StencilOperation pass,
                                 CompareOp comparison) {}
