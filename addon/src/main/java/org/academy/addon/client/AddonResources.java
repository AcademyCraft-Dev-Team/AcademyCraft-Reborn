package org.academy.addon.client;

import net.minecraft.resources.ResourceLocation;

import static org.academy.AcademyCraft.academy;

public final class AddonResources {
    public static final int ACCENT_DARKMATTER = 0xFF8E99F3;
    public static final int ACCENT_MENTALOUT = 0xFFF5B041;

    private AddonResources() {
    }

    public static final class textures {
        public static final ResourceLocation ICON_DARKMATTER = academy("textures/ability/darkmatter/icon.png");
        public static final ResourceLocation darkmatter_shaping_icon = academy("textures/ability/darkmatter/skill/darkmatter_shaping/icon.png");
        public static final ResourceLocation darkmatter_disassemble_icon = academy("textures/ability/darkmatter/skill/darkmatter_disassemble/icon.png");
        public static final ResourceLocation darkmatter_phase_tuning_icon = academy("textures/ability/darkmatter/skill/darkmatter_phase_tuning/icon.png");
        public static final ResourceLocation darkmatter_cut_icon = academy("textures/ability/darkmatter/skill/darkmatter_cut/icon.png");
        public static final ResourceLocation darkmatter_cut_slash_effect_1 = academy("textures/ability/darkmatter/skill/darkmatter_cut/effect/darkmatter_cut_slash_1.png");
        public static final ResourceLocation darkmatter_cut_slash_effect_2 = academy("textures/ability/darkmatter/skill/darkmatter_cut/effect/darkmatter_cut_slash_2.png");
        public static final ResourceLocation darkmatter_cut_slash_effect_3 = academy("textures/ability/darkmatter/skill/darkmatter_cut/effect/darkmatter_cut_slash_3.png");
        public static final ResourceLocation darkmatter_cut_slash_effect_4 = academy("textures/ability/darkmatter/skill/darkmatter_cut/effect/darkmatter_cut_slash_4.png");
        public static final ResourceLocation darkmatter_radiation_icon = academy("textures/ability/darkmatter/skill/darkmatter_radiation/icon.png");
        public static final ResourceLocation darkmatter_repair_icon = academy("textures/ability/darkmatter/skill/darkmatter_repair/icon.png");
        public static final ResourceLocation darkmatter_creation_icon = academy("textures/ability/darkmatter/skill/darkmatter_creation/icon.png");
        public static final ResourceLocation darkmatter_beetle = academy("textures/entity/darkmatter_beetle.png");
        public static final ResourceLocation darkmatter_six_wings_icon = academy("textures/ability/darkmatter/skill/darkmatter_six_wings/icon.png");
        public static final ResourceLocation darkmatter_six_wings_effect = academy("textures/ability/darkmatter/skill/darkmatter_six_wings/effect/darkmatter_six_wings.png");

        public static final class ability {
            public static final class mentalout {
                public static final ResourceLocation icon = academy("textures/ability/mentalout/icon.png");

                private mentalout() {
                }

                public static final class skill {
                    private skill() {
                    }

                    public static final class impression_manipulation {
                        public static final ResourceLocation icon = academy("textures/ability/mentalout/skill/impression_manipulation/icon.png");

                        private impression_manipulation() {
                        }
                    }

                    public static final class mental_intervention {
                        public static final ResourceLocation icon = academy("textures/ability/mentalout/skill/mental_intervention/icon.png");

                        private mental_intervention() {
                        }
                    }

                    public static final class mental_intrusion {
                        public static final ResourceLocation icon = academy("textures/ability/mentalout/skill/mental_intrusion/icon.png");

                        private mental_intrusion() {
                        }
                    }

                    public static final class mental_takeover {
                        public static final ResourceLocation icon = academy("textures/ability/mentalout/skill/mental_takeover/icon.png");

                        private mental_takeover() {
                        }
                    }

                    public static final class mental_stupor {
                        public static final ResourceLocation icon = academy("textures/ability/mentalout/skill/mental_stupor/icon.png");

                        private mental_stupor() {
                        }
                    }

                    public static final class target_misidentification {
                        public static final ResourceLocation icon = academy("textures/ability/mentalout/skill/target_misidentification/icon.png");

                        private target_misidentification() {
                        }
                    }

                    public static final class sensory_distortion {
                        public static final ResourceLocation icon = academy("textures/ability/mentalout/skill/sensory_distortion/icon.png");

                        private sensory_distortion() {
                        }
                    }

                    public static final class precision_operation {
                        public static final ResourceLocation icon = academy("textures/ability/mentalout/skill/precision_operation/icon.png");

                        private precision_operation() {
                        }
                    }

                    public static final class wide_area_interference {
                        public static final ResourceLocation icon = precision_operation.icon;

                        private wide_area_interference() {
                        }
                    }
                }
            }

        }
    }

    public static final class ui {
        public static final class darkmatter_creation {
            public static final float panel_width = 540f;
            public static final float panel_height = 320f;
            public static final float panel_min_width = 300f;
            public static final float panel_min_height = 220f;
            public static final float panel_margin = 12f;
            public static final float panel_alpha = 0.43f;
            public static final float title_height = 18f;
            public static final float tab_height = 19f;
            public static final float tab_gap = 3f;
            public static final float slot_button_width = 34f;
            public static final float slot_button_height = 18f;
            public static final float action_button_height = 20f;
            public static final float save_button_width = 92f;
            public static final float summon_button_width = 100f;
            public static final float preview_width = 166f;
            public static final int accent = 0xFF55C8E8;
            public static final int control = 0x45101820;
            public static final int control_hover = 0x70465A64;
            public static final int control_active = 0x9855C8E8;
            public static final int rail_idle = 0x55FFFFFF;
            public static final int danger = 0xA0502028;
            public static final int danger_base = 0x60402028;
            public static final int danger_pressed = 0xD0783038;
            public static final int rule_soft = 0x60FFFFFF;
            public static final int divider = 0x28FFFFFF;
            public static final int seek_track = 0x50101820;
            public static final int tooltip_bg = 0xD9101010;
            public static final int tooltip_text = 0xFFFFFFFF;
            public static final int tooltip_description = 0xFF9AA4AA;

            private darkmatter_creation() {
            }
        }

    }
}
