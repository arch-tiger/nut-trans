package io.github.archtiger.nut.trans.base.internal.utils;

import org.jetbrains.annotations.ApiStatus;

/**
 * 调用点采集工具：按 {@link StackWalker} 惰性定位首个非忽略帧，用于重复注册来源诊断。
 *
 * @author LiXin
 * @since 2027/01/02
 */
@ApiStatus.Internal
public final class CallerOriginUtil {

    private static final StackWalker WALKER = StackWalker.getInstance();

    private CallerOriginUtil() {
    }

    /**
     * 取首个类名不在 {@code ignored} 中的调用点，格式为 {@code 类.方法(文件:行号)}；无匹配时返回 {@code unknown}。
     */
    public static String of(Class<?>... ignored) {
        return WALKER.walk(frames -> frames
                .filter(frame -> !isIgnored(frame, ignored))
                .findFirst()
                .map(frame -> frame.getClassName() + "." + frame.getMethodName()
                        + "(" + frame.getFileName() + ":" + frame.getLineNumber() + ")")
                .orElse("unknown"));
    }

    private static boolean isIgnored(StackWalker.StackFrame frame, Class<?>[] ignored) {
        String name = frame.getClassName();
        if (name.equals(CallerOriginUtil.class.getName())) {
            return true;
        }
        for (Class<?> type : ignored) {
            if (name.equals(type.getName())) {
                return true;
            }
        }
        return false;
    }
}
