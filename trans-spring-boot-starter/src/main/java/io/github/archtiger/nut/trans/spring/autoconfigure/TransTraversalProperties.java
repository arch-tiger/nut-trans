package io.github.archtiger.nut.trans.spring.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code plant-zen.nut.trans.traversal} 配置：声明需登记为可钻的类型与基础包名。
 * <p>
 * 由 {@link TransTraversalRegistrar} 在容器单例就绪后转发到 {@code TransTraversal}
 * 的登记入口，累积登记、不移除。
 *
 * @since : 2026/12/23
 */
@ConfigurationProperties(prefix = "plant-zen.nut.trans.traversal")
public class TransTraversalProperties {

    private List<Class<?>> types = new ArrayList<>();

    private List<String> packages = new ArrayList<>();

    public List<Class<?>> getTypes() {
        return types;
    }

    public void setTypes(List<Class<?>> types) {
        this.types = types;
    }

    public List<String> getPackages() {
        return packages;
    }

    public void setPackages(List<String> packages) {
        this.packages = packages;
    }
}
