/*
 * Copyright 2021 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.shadowoflies.yaml.shade.nb;

import java.util.MissingResourceException;
import org.openide.filesystems.FileObject;
import org.openide.util.NbBundle;

/**
 *
 * @author Gavin Boshoff
 */
public final class CommonUtil {

    static String getLocalized(final String key) {
        String localized;

        try {
            localized = NbBundle.getMessage(CommonUtil.class, key);
        } catch (MissingResourceException mre) {
            localized = key;
        }

        return localized;
    }

    static boolean isYamlFile(final FileObject file) {
        return file != null
                && !file.isFolder()
                && equalsAnyIgnoreCase(file.getExt(), "yaml", "yml");
    }

    private static boolean equalsAnyIgnoreCase(String test, String... matches) {
        for (String match : matches) {
            if (equalsIgnoreCase(test, match)) {
                return true;
            }
        }

        return false;
    }

    @SuppressWarnings("StringEquality")
    private static boolean equalsIgnoreCase(String cs1, String cs2) {
        if (cs1 == cs2) {
            return true;
        }

        if (cs1 == null || cs2 == null) {
            return false;
        }

        return cs1.equalsIgnoreCase(cs2);
    }

    private CommonUtil() {}
}
