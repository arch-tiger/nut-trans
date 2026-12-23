package io.github.archtiger.nut.trans.spring.autoconfigure;

import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.TransKit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 {@link TransTraversalRegistrar} 的 yml 配置登记行为。
 * <p>
 * 通过 {@link ApplicationContextRunner} 驱动自动装配，聚焦：types 精确登记、
 * packages 前缀登记、未配置零动作、非法项启动失败。
 *
 * @author : LiXin
 * @date : 2026/12/23
 */
class TransTraversalRegistrarTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TransAutoConfiguration.class));

    /**
     * types 配置的类按运行时类登记为可钻，包装层内的 Translatable 被发现并翻译。
     */
    // TC-SPRING-007: types 配置登记为可钻
    @Test
    void typesAreRegisteredAsDescendable() {
        contextRunner.withPropertyValues("plant-zen.nut.trans.traversal.types=" + TypeWrapper.class.getName())
                .run(context -> {
                    assertThat(context.getStartupFailure()).isNull();
                    TypeWrapper wrapper = new TypeWrapper(new Target(1));
                    TransKit.applyDeep(wrapper);
                    assertThat(wrapper.target.text).isEqualTo("one");
                });
    }

    /**
     * packages 配置按类名前缀登记为可钻，包装层内的 Translatable 被发现并翻译。
     */
    // TC-SPRING-008: packages 配置按前缀登记
    @Test
    void packagesAreRegisteredByClassNamePrefix() {
        String prefix = PackageWrapper.class.getName().replace("PackageWrapper", "PackageWrap");
        contextRunner.withPropertyValues("plant-zen.nut.trans.traversal.packages=" + prefix)
                .run(context -> {
                    assertThat(context.getStartupFailure()).isNull();
                    PackageWrapper wrapper = new PackageWrapper(new Target(2));
                    TransKit.applyDeep(wrapper);
                    assertThat(wrapper.target.text).isEqualTo("two");
                });
    }

    /**
     * 未配置可钻类型时，未登记包装层不穿透，内部 Translatable 不被发现。
     */
    // TC-SPRING-009: 未配置时包装层不穿透
    @Test
    void noConfigLeavesWrapperUndescendable() {
        contextRunner.run(context -> {
            assertThat(context.getStartupFailure()).isNull();
            UnregisteredWrapper wrapper = new UnregisteredWrapper(new Target(1));
            TransKit.applyDeep(wrapper);
            assertThat(wrapper.target.text).isNull();
        });
    }

    /**
     * 包前缀为 null 或空时，登记失败并阻止容器启动。
     */
    // TC-SPRING-010: 空包前缀启动失败
    @Test
    void invalidPackagePrefixFailsAtStartup() {
        contextRunner.withPropertyValues("plant-zen.nut.trans.traversal.packages[0]=")
                .run(context -> assertThat(context).getFailure()
                        .hasMessage("package prefix must not be null or empty"));
    }

    /**
     * types 中的类名无法加载时，属性绑定失败并阻止容器启动。
     */
    // TC-SPRING-011: 无法加载的类型名启动失败
    @Test
    void unknownTypeNameFailsAtStartup() {
        contextRunner.withPropertyValues(
                        "plant-zen.nut.trans.traversal.types=io.github.archtiger.nut.trans.spring.autoconfigure.NotAClass")
                .run(context -> assertThat(context).hasFailed());
    }

    /**
     * 按 types 登记的包装层夹具。
     */
    static class TypeWrapper {

        final Target target;

        TypeWrapper(Target target) {
            this.target = target;
        }
    }

    /**
     * 按 packages 前缀登记的包装层夹具。
     */
    static class PackageWrapper {

        final Target target;

        PackageWrapper(Target target) {
            this.target = target;
        }
    }

    /**
     * 从未登记的包装层夹具。
     */
    static class UnregisteredWrapper {

        final Target target;

        UnregisteredWrapper(Target target) {
            this.target = target;
        }
    }

    /**
     * 翻译目标：被包装在可钻层内部，需要穿透后才能被发现。
     */
    static class Target implements Translatable {

        private final Integer code;

        @TransBind(from = "code", resolver = CodeDict.class)
        private String text;

        Target(Integer code) {
            this.code = code;
        }
    }

    /**
     * 字典枚举：无需注册即可双向解析。
     */
    enum CodeDict implements Dict<Integer, String, CodeDict> {

        ONE(1, "one"),
        TWO(2, "two");

        private final Integer key;
        private final String value;

        CodeDict(Integer key, String value) {
            this.key = key;
            this.value = value;
        }

        @Override
        public Integer getKey() {
            return key;
        }

        @Override
        public String getValue() {
            return value;
        }
    }
}
