package org.academy.api.common.network;

import java.util.function.Function;
import com.mojang.datafixers.util.Function7;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

public final class AcademyStreamCodecs {
    public static final StreamCodec<ByteBuf, Long> LONG = StreamCodec.of(ByteBuf::writeLong, ByteBuf::readLong);
    public static final StreamCodec<ByteBuf, Vec3> VEC3 = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x,
            ByteBufCodecs.DOUBLE, Vec3::y,
            ByteBufCodecs.DOUBLE, Vec3::z,
            Vec3::new
    );

    public static <B, T, A1, A2, A3, A4, A5, A6, A7> StreamCodec<B, T> composite(
            StreamCodec<? super B, A1> first, Function<T, A1> getFirst,
            StreamCodec<? super B, A2> second, Function<T, A2> getSecond,
            StreamCodec<? super B, A3> third, Function<T, A3> getThird,
            StreamCodec<? super B, A4> fourth, Function<T, A4> getFourth,
            StreamCodec<? super B, A5> fifth, Function<T, A5> getFifth,
            StreamCodec<? super B, A6> sixth, Function<T, A6> getSixth,
            StreamCodec<? super B, A7> seventh, Function<T, A7> getSeventh,
            Function7<A1, A2, A3, A4, A5, A6, A7, T> construct) {
        return StreamCodec.of((buffer, value) -> {
            first.encode(buffer, getFirst.apply(value));
            second.encode(buffer, getSecond.apply(value));
            third.encode(buffer, getThird.apply(value));
            fourth.encode(buffer, getFourth.apply(value));
            fifth.encode(buffer, getFifth.apply(value));
            sixth.encode(buffer, getSixth.apply(value));
            seventh.encode(buffer, getSeventh.apply(value));
        }, buffer -> construct.apply(first.decode(buffer), second.decode(buffer), third.decode(buffer),
                fourth.decode(buffer), fifth.decode(buffer), sixth.decode(buffer), seventh.decode(buffer)));
    }

    private AcademyStreamCodecs() {
    }
}
