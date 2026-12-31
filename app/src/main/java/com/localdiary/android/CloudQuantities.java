package com.localdiary.android;

import java.util.regex.Pattern;

/** Filters quantity tokens after segmentation, so phrases inside a name stay intact. */
public final class CloudQuantities {
    private static final String NUMBER = "(?:第)?[零〇一二两三四五六七八九十百千万亿几数半0-9]+";
    private static final String UNIT = "[个只杯瓶碗盘份盒袋块片颗粒场局轮次趟遍本册页篇张封件条根支枝把双对位家间座辆部套批组段枚朵束口圈首顿餐种]";
    private static final Pattern NUMERAL = Pattern.compile(NUMBER);
    private static final Pattern QUANTITY = Pattern.compile(NUMBER + "(?:来|多)?(?:" + UNIT + "儿?)?");
    private static final Pattern CLASSIFIER = Pattern.compile(UNIT + "儿?");
    private boolean afterNumeral;

    public boolean omit(String token) {
        if (token.trim().isEmpty()) return true;
        boolean omit = QUANTITY.matcher(token).matches()
                || (afterNumeral && CLASSIFIER.matcher(token).matches());
        afterNumeral = NUMERAL.matcher(token).matches();
        return omit;
    }
}
