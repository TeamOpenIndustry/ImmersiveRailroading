package cam72cam.immersiverailroading.library;

import cam72cam.mod.text.TextUtil;

import java.util.Locale;

public enum SwitchState {
	NONE,
	STRAIGHT,
	TURN,
	TURN_BRANCH2,
	TURN_BRANCH3,
	TURN_BRANCH4,
	TURN_BRANCH5,
	;

	public static final int MAX_BRANCHES = TURN_BRANCH5.routeIndex();

	public int routeIndex() {
		return Math.max(0, ordinal() - STRAIGHT.ordinal());
	}

	@Override
	public String toString() {
		return TextUtil.translate("immersiverailroading:switch_state." + super.toString().toLowerCase(Locale.ROOT));
	}
}
