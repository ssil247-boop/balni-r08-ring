package com.balni.r08ring.core;

/**
 * 제스처 결과 → 확인음. 앱 안(Activity)과 앱 밖(접근성 서비스)이 같은 소리를 내도록 한 곳에 모았다.
 *
 * <table>
 *   <tr><th>결과</th><th>소리</th></tr>
 *   <tr><td>{@link GestureRouter.Kind#WAIT} 탭이 하나 먹음</td><td>틱</td></tr>
 *   <tr><td>{@link GestureRouter.Kind#MOVE_FORWARD} 아래로 스와이프</td><td>낮은 톡</td></tr>
 *   <tr><td>{@link GestureRouter.Kind#MOVE_BACKWARD} 위로 스와이프</td><td>높은 톡</td></tr>
 *   <tr><td>{@link GestureRouter.Kind#SLOT}·{@link GestureRouter.Kind#COMBO_UP}·{@link GestureRouter.Kind#COMBO_DOWN}·{@link GestureRouter.Kind#HOLD} 확정</td><td>띠릭</td></tr>
 *   <tr><td>{@link GestureRouter.Kind#BLOCKED} 절전 모드 차단</td><td>뚜</td></tr>
 * </table>
 */
public final class SoundPlan {

    private SoundPlan() {
    }

    /** 이 결과에 낼 소리. 낼 소리가 없으면 null(중복으로 무시된 입력 등). */
    public static ToneGen.Cue forKind(GestureRouter.Kind kind) {
        if (kind == null) {
            return null;
        }
        switch (kind) {
            case WAIT:
                return ToneGen.Cue.TAP;
            case MOVE_FORWARD:
                return ToneGen.Cue.SWIPE_DOWN;
            case MOVE_BACKWARD:
                return ToneGen.Cue.SWIPE_UP;
            case SLOT:
            case COMBO_UP:
            case COMBO_DOWN:
            case HOLD:
                return ToneGen.Cue.CONFIRM;
            case BLOCKED:
                return ToneGen.Cue.BLOCKED;
            case NOTHING:
            default:
                return null;
        }
    }
}
