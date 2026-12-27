package cam72cam.immersiverailroading.library;

import cam72cam.mod.text.TextUtil;

public enum GuiText {
	LABEL_BRAKE("label.brake"),
	LABEL_THROTTLE("label.throttle"),
	LABEL_REVERSER("label.reverser"),
	LABEL_LENGTH("label.length"),
	LABEL_NO_LENGTH("label.no_length"),
	LABEL_RADIUS("label.radius"),
	LABEL_LENGTH_RADIUS("label.length_radius"),
	LABEL_TRANSITION_RADIUS("label.transition_radius"),
	LABEL_SWAP_RADIUS("label.swap_radius"),
	LABEL_HEIGHT_OFFSET("label.height_offset"),
	LABEL_RESET_HEIGHT_OFFSET("label.reset_height_offset"),
	LABEL_PITCH("label.pitch"),
	LABEL_RESET_PITCH("label.reset_pitch"),
	LABEL_PITCH_SETTING_COMMON("label.pitch_setting_common"),
	LABEL_PITCH_SETTING_MIX("label.pitch_setting_mix"),
	LABEL_PITCH_SETTING_DEGREE("label.pitch_setting_degree"),
	LABEL_PITCH_SETTING("label.pitch_setting"),
	LABEL_POS_YAW_TYPE("label.pos_yaw_type"),
	LABEL_NEAR("label.near"),
	LABEL_FAR("label.far"),
	LABEL_SNAP_POS("label.snap_pos"),
	LABEL_SNAP_INVERTED("label.snap_inverted"),
	LABEL_SNAP_POS_OFFSET("label.snap_pos_offset"),
	LABEL_SNAP_HEIGHT("label.snap_height"),
	LABEL_SNAP_YAW("label.snap_yaw"),
	LABEL_SNAP_PITCH("label.snap_pitch"),
	LABEL_SNAP_ROLL("label.snap_roll"),
	LABEL_BED_THICKNESS("label.bed_thickness"),
	LABEL_TRACK_PIVOT_OFFSET("label.track_pivot_offset"),
	SLIDER_ZOOM("slider.zoom"), //Need colon
	SELECTOR_PAGE("selector.page"),
	SELECTOR_TYPE("selector.type"),
	SELECTOR_QUARTERS("selector.quarters"),
	SELECTOR_CURVOSITY("selector.curvosity"),
	SELECTOR_RAIL_BED("selector.rail_bed"),
	SELECTOR_RAIL_BED_FILL("selector.rail_bed_fill"),
	SELECTOR_POSITION("selector.position"),
	SELECTOR_POSITION_NEAR("selector.position.near"),
	SELECTOR_POSITION_FAR("selector.position.far"),
	SELECTOR_YAW_ALIGN("selector.yaw_alignment"),
	SELECTOR_SMOOTHING("selector.smoothing"),
	SELECTOR_DIRECTION("selector.direction"),
	SELECTOR_PLACE_BLUEPRINT("selector.place_blueprint"),
	SELECTOR_GRADE_CROSSING("selector.grade_crossing"),
	SELECTOR_GAUGE("selector.gauge"),
	SELECTOR_TRACK("selector.track"),
	SELECTOR_TRANSFER_TABLE_ENTRY_COUNT("selector.transfer_table_entry_count"),
	SELECTOR_TRANSFER_TABLE_ENTRY_SPACING("selector.transfer_table_entry_spacing"),
	SELECTOR_TILE_TILT("selector.tile_tilt"),
	SELECTOR_ROLL_EFFECT_TILE("selector.roll_effect_tile"),
	SELECTOR_DEGREE_MODE("selector.degree_mode"),
	SELECTOR_OFFSET_VERT_BY_NORMAL_MODE("selector.offset_vert_by_normal_mode"),
	SELECTOR_AUGMENT_DETECT("selector.augment.detect"),
	SELECTOR_AUGMENT_REDSTONE("selector.augment.redstone"),
	SELECTOR_AUGMENT_PUSHPULL("selector.augment.pushpull"),
	SELECTOR_AUGMENT_COUPLER("selector.augment.coupler"),
	SELECTOR_AUGMENT_CONTROL("selector.augment.control"),
	SELECTOR_PLATE_TYPE("selector.plate_type"),
	SELECTOR_PLATE_BOILER("selector.plate_boiler"),
	SELECTOR_CAST_SINGLE("selector.cast_single"),
	SELECTOR_CAST_REPEAT("selector.cast_repeat"),
	SELECTOR_PAINTBRUSH_RANDOM("selector.paintbrush_random"),
	SELECTOR_PAINTBRUSH_TO_STOCK("selector.paintbrush_apply_to_stock"),
	SELECTOR_PAINTBRUSH_TO_TRAIN("selector.paintbrush_apply_to_train"),
	SELECTOR_TRACK_PIVOT_TYPE("selector.track_pivot_type"),
	SELECTOR_TYPEWRITER_TEXT("selector.typewriter_text"),
	SELECTOR_TYPEWRITER_FONT("selector.typewriter_font"),
	SELECTOR_TYPEWRITER_COLOR("selector.typewriter_color"),
	SELECTOR_TYPEWRITER_ALIGN("selector.typewriter_align"),
	SELECTOR_TYPEWRITER_VERT_ALIGN("selector.typewriter_vert_align"),
	SELECTOR_TYPEWRITER_SPACING("selector.typewriter_spacing"),
	SELECTOR_TYPEWRITER_OFFSET("selector.typewriter_offset"),
	SELECTOR_TYPEWRITER_SCALE("selector.typewriter_scale"),

	TRACK_TYPE("track.type"),
	TRACK_LENGTH("track.length"),
	TRACK_GAUGE("track.gauge"),
	TRACK_QUARTERS("track.quarters"),
	TRACK_CURVOSITY("track.curvosity"),
	TRACK_RAIL_BED("track.rail_bed"),
	TRACK_RAIL_BED_FILL("track.rail_bed_fill"),
	TRACK_POSITION("track.position"),
	TRACK_POSITION_NEAR("track.position.near"),
	TRACK_POSITION_FAR("track.position.far"),
	TRACK_SMOOTHING("track.smoothing"),
	TRACK_DIRECTION("track.direction"),
	TRACK_PLACE_BLUEPRINT_TRUE("track.place_blueprint_true"),
	TRACK_PLACE_BLUEPRINT_FALSE("track.place_blueprint_false"),

	TRACK_EXTRA_ARC_LEN_FACTOR("track.arc_len_factor"),
	TRACK_EXTRA_ROLL_OFFSET_TYPE("track.roll_offset_type"),
	TRACK_EXTRA_INSERT_POINT("track.extra_insert_point"),
	TRACK_EXTRA_DELETE_POINT("track.extra_delete_point"),
	TRACK_EXTRA_POINT_VALUE_M("track.extra_point_value_m"),
	TRACK_EXTRA_POINT_VALUE_CM_DEGREE("track.extra_point_value_cm_degree"),
	TRACK_EXTRA_POINT_SLOPE("track.extra_point_slope"),
	TRACK_EXTRA_POINT_WEIGHT("track.extra_point_weight"),
	TRACK_EXTRA_RESET("track.extra_reset"),
	TRACK_EXTRA_EDIT_LEFT("track.extra_edit_left"),
	TRACK_EXTRA_EDIT_RIGHT("track.extra_edit_right"),

	TRACK_EXTRA_TO_MAIN("track.extra_trackgui"),
	TRACK_MAIN_TO_EXTRA("track.extragui"),
	TRACK_MAIN_TO_END_POINT("track.endpointgui"),
	
	LOCO_WORKS("loco.works"),
//	LOCO_HORSE_POWER("loco.horse_power"),
	LOCO_POWER("loco.power"),
	LOCO_TRACTION("loco.tractive_effort"),
	LOCO_MAX_SPEED("loco.max_speed"),
	GAUGE_TOOLTIP("stock.gauge"),
	RAW_CAST_TOOLTIP("cast.raw"),
	TANK_CAPACITY_TOOLTIP("stock.tank_capacity"),
	FREIGHT_CAPACITY_TOOLTIP("stock.freight_capacity"),
	WEIGHT_TOOLTIP("stock.weight"),
	TEXTURE_TOOLTIP("stock.texture"),
	SWITCH_KEY_TOOLTIP("item.switch_key"),
	SWITCH_KEY_DATA_TOOLTIP("item.switch_key.data"),
	RADIO_CARD_LINKED_TO("item.radio_card.linked_to"),
	RADIO_CARD_NOT_LINKED("item.radio_card.not_linked"),
	MODELER_TOOLTIP("stock.modeler"),
	PACK_TOOLTIP("stock.pack"),
	TAG_TOOLTIP("stock.tag"),
	TRACK_SWITCHER_TOOLTIP("item.track_exchanger"),
	PAINT_BRUSH_MODE_TOOLTIP("item.paint_brush.mode"),
	PAINT_BRUSH_DESCRIPTION_TOOLTIP("item.paint_brush.description"),
	REMOTE_CONTROL_LINKED_TOOLTIP("item.remote_control_linked"),
	REMOTE_CONTROL_NOT_LINKED_TOOLTIP("item.remote_control_not_linked"),

	LABEL_CURRENT_AUGMENT("label.current_augment"),
	LABEL_ACTUATOR_FILTER("label.actuator_filter"),
	LABEL_INCLUDED_TAG("label.included_tag"),
	LABEL_EXCLUDED_TAG("label.excluded_tag"),

	ON("overlay.on"),
	OFF("overlay.off"),
	NONE("none"),
	;

	private final String value;
  
	GuiText(String value) {
		this.value = value;
	}
	
	public String getRaw() {
		return "gui.immersiverailroading:" + value;
	}

	public String getValue() {
		return value;
	}

	@Override
	public String toString() {
		return TextUtil.translate(getRaw());
	}
	
	public String toString(Object...objects) {
		return TextUtil.translate(getRaw(), objects);
	}
}
