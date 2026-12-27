package io.github.archtiger.nut.trans.spring.autoconfigure.pkgfixture;

import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.Translatable;

public class PackageWrapper {

    public final Target target;

    public PackageWrapper(Target target) {
        this.target = target;
    }

    public static class Target implements Translatable {

        private final Integer code;

        @TransBind(from = "code", resolver = CodeDict.class)
        public String text;

        public Target(Integer code) {
            this.code = code;
        }
    }

    public enum CodeDict implements Dict<Integer, String, CodeDict> {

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
