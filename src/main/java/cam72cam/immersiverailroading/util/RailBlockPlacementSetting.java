package cam72cam.immersiverailroading.util;

import cam72cam.mod.serialization.*;

import java.util.function.Consumer;

@TagMapped(RailBlockPlacementSetting.TagMapper.class)
public record RailBlockPlacementSetting(
        boolean placeRailGag,
        double railPosition
){
    public RailBlockPlacementSetting() {
        this(true);
    }

    public RailBlockPlacementSetting(boolean placeRailGag) {
        this(placeRailGag, 0.5);
    }

    public RailBlockPlacementSetting {
        railPosition = Double.isFinite(railPosition) ? MathUtil.clamp(railPosition, 0, 1) : 0.5;
    }

    public static class Mutable {
        @TagField("placeRailGag")
        public boolean placeRailGag;
        @TagField("railPosition")
        public double railPosition;

        public Mutable(RailBlockPlacementSetting setting) {
            this.placeRailGag = setting.placeRailGag;
            this.railPosition = setting.railPosition;
        }

        public Mutable(TagCompound data) throws SerializationException {
            this(new RailBlockPlacementSetting());
            TagSerializer.deserialize(data, this);
        }

        public RailBlockPlacementSetting immutable() {
            return new RailBlockPlacementSetting(
                    placeRailGag, railPosition
            );
        }
    }

    public RailBlockPlacementSetting.Mutable mutable() {
        return new RailBlockPlacementSetting.Mutable(this);
    }

    public RailBlockPlacementSetting with(Consumer<RailBlockPlacementSetting.Mutable> mod) {
        RailBlockPlacementSetting.Mutable mutable = mutable();
        mod.accept(mutable);
        return mutable.immutable();
    }

    static class TagMapper implements cam72cam.mod.serialization.TagMapper<RailBlockPlacementSetting> {
        @Override
        public TagAccessor<RailBlockPlacementSetting> apply(Class<RailBlockPlacementSetting> type, String fieldName, TagField tag) {
            return new TagAccessor<>(
                    (d, o) -> {
                        if (o == null) {
                            d.remove(fieldName);
                            return;
                        }
                        TagCompound target = new TagCompound();
                        try {
                            TagSerializer.serialize(target, o.mutable());
                        } catch (SerializationException e) {
                            throw new RuntimeException(e);
                        }
                        d.set(fieldName, target);
                    },
                    d -> {
                        if(!d.hasKey(fieldName)){
                            return null;
                        }
                        try {
                            return new RailBlockPlacementSetting.Mutable(d.get(fieldName)).immutable();
                        } catch (SerializationException e) {
                            throw new RuntimeException(e);
                        }
                    }
            );
        }
    }
}
