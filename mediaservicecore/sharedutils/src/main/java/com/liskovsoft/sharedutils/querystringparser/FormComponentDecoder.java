package com.liskovsoft.sharedutils.querystringparser;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.regex.Pattern;

public final class FormComponentDecoder {
    private static final Pattern LITERAL_PERCENT = Pattern.compile("%(?![0-9A-Fa-f]{2})");

    private FormComponentDecoder() {}

    public static String decode(String component) throws UnsupportedEncodingException {
        try {
            return URLDecoder.decode(component, "UTF-8");
        } catch (IllegalArgumentException malformedEscape) {
            // Escape only stray percent signs. Valid escapes still decode exactly once.
            String repaired = LITERAL_PERCENT.matcher(component).replaceAll("%25");
            return URLDecoder.decode(repaired, "UTF-8");
        }
    }
}
