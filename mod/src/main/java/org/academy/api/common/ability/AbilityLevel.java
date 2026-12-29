package org.academy.api.common.ability;

public enum AbilityLevel {
    LEVEL0(0),
    LEVEL1(1),
    LEVEL2(2),
    LEVEL3(3),
    LEVEL4(4),
    LEVEL5(5),
    LEVEL6(6);

    final float basicCP;
    final int levelCode;

    AbilityLevel(int levelCode) {
        this.basicCP = 100f;
        this.levelCode = levelCode;
    }

    public static AbilityLevel fromLevelCode(int levelCode) {
        for (var level : values()) {
            if (level.getLevelCode() == levelCode) {
                return level;
            }
        }
        throw new IllegalArgumentException("No ability level found with level code " + levelCode);
    }

    public float getBasicCP() {
        return basicCP;
    }

    public int getLevelCode() {
        return levelCode;
    }
}
