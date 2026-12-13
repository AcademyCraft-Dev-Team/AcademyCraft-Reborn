#moj_import <minecraft:projection.glsl>

// Older Iris packs use forward Z. Compare in reversed Z, but unproject the
// original sample with the matching world matrix, not the normalized depth.
bool cutUsesForwardZ() {
    return ProjMat[2][2] < 0.0;
}

float cutReversedDepth(float rawDepth) {
    return cutUsesForwardZ() ? 1.0 - rawDepth : rawDepth;
}
