package org.academy.internal.server.misaka;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

public final class MisakaComputeWindowMath {
    private MisakaComputeWindowMath() {
    }

    public record Call(ResourceLocation id, float want, int weight) {
    }

    public record Grant(ResourceLocation id, float amount) {
    }

    public static List<Grant> flushActualCalls(float remaining, List<Call> calls) {
        var out = new ArrayList<Grant>();
        if (calls == null || calls.isEmpty() || !(remaining > 0.0f)) {
            return out;
        }
        if (calls.size() == 1) {
            var call = calls.getFirst();
            float grant = Math.min(Math.max(0.0f, call.want()), remaining);
            if (grant > 0.0f) {
                out.add(new Grant(call.id(), grant));
            }
            return out;
        }
        float weightSum = 0.0f;
        for (var call : calls) {
            weightSum += Math.max(0, call.weight());
        }
        if (!(weightSum > 0.0f)) {
            return out;
        }
        float[] grant = new float[calls.size()];
        float rem = remaining;

        for (int i = 0; i < calls.size(); i++) {
            var call = calls.get(i);
            float soft = remaining * (Math.max(0, call.weight()) / weightSum);
            float g = Math.min(Math.max(0.0f, call.want()), Math.min(soft, rem));
            grant[i] = g;
            rem -= g;
        }

        float weightLeft = 0.0f;
        for (int i = 0; i < calls.size(); i++) {
            float left = Math.max(0.0f, calls.get(i).want() - grant[i]);
            if (left > 1.0e-7f) {
                weightLeft += Math.max(0, calls.get(i).weight());
            }
        }
        if (rem > 1.0e-7f && weightLeft > 0.0f) {
            float rem2 = rem;
            float pool2 = rem;
            for (int i = 0; i < calls.size(); i++) {
                float left = Math.max(0.0f, calls.get(i).want() - grant[i]);
                if (!(left > 1.0e-7f)) {
                    continue;
                }
                float soft = pool2 * (Math.max(0, calls.get(i).weight()) / weightLeft);
                float extra = Math.min(left, Math.min(soft, rem2));
                grant[i] += extra;
                rem2 -= extra;
            }
            rem = rem2;
        }
        for (int i = 0; i < calls.size(); i++) {
            if (grant[i] > 1.0e-7f) {
                out.add(new Grant(calls.get(i).id(), grant[i]));
            }
        }
        return out;
    }

    public static float totalGranted(List<Grant> grants) {
        float sum = 0.0f;
        if (grants == null) {
            return 0.0f;
        }
        for (var g : grants) {
            sum += Math.max(0.0f, g.amount());
        }
        return sum;
    }

    public static float forceDelivery(float reserved, float leftover, int selfWeight, int forceWeightSum) {
        float extra = forceWeightSum <= 0
                ? 0.0f
                : leftover * (Math.max(0, selfWeight) / (float) forceWeightSum);
        return Math.max(0.0f, reserved) + Math.max(0.0f, extra);
    }
}
