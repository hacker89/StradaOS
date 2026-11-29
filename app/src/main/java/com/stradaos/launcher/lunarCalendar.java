package com.stradaos.launcher;

/** 本地农历/节日计算：1900-2100，无网络、无权限、无第三方依赖。 */
final class lunarCalendar {

    private static final int[] LUNAR_INFO = {
        0x04bd8,0x04ae0,0x0a570,0x054d5,0x0d260,0x0d950,0x16554,0x056a0,0x09ad0,0x055d2,
        0x04ae0,0x0a5b6,0x0a4d0,0x0d250,0x1d255,0x0b540,0x0d6a0,0x0ada2,0x095b0,0x14977,
        0x04970,0x0a4b0,0x0b4b5,0x06a50,0x06d40,0x1ab54,0x02b60,0x09570,0x052f2,0x04970,
        0x06566,0x0d4a0,0x0ea50,0x06e95,0x05ad0,0x02b60,0x186e3,0x092e0,0x1c8d7,0x0c950,
        0x0d4a0,0x1d8a6,0x0b550,0x056a0,0x1a5b4,0x025d0,0x092d0,0x0d2b2,0x0a950,0x0b557,
        0x06ca0,0x0b550,0x15355,0x04da0,0x0a5d0,0x14573,0x052d0,0x0a9a8,0x0e950,0x06aa0,
        0x0aea6,0x0ab50,0x04b60,0x0aae4,0x0a570,0x05260,0x0f263,0x0d950,0x05b57,0x056a0,
        0x096d0,0x04dd5,0x04ad0,0x0a4d0,0x0d4d4,0x0d250,0x0d558,0x0b540,0x0b6a0,0x195a6,
        0x095b0,0x049b0,0x0a974,0x0a4b0,0x0b27a,0x06a50,0x06d40,0x0af46,0x0ab60,0x09570,
        0x04af5,0x04970,0x064b0,0x074a3,0x0ea50,0x06b58,0x055c0,0x0ab60,0x096d5,0x092e0,
        0x0c960,0x0d954,0x0d4a0,0x0da50,0x07552,0x056a0,0x0abb7,0x025d0,0x092d0,0x0cab5,
        0x0a950,0x0b4a0,0x0baa4,0x0ad50,0x055d9,0x04ba0,0x0a5b0,0x15176,0x052b0,0x0a930,
        0x07954,0x06aa0,0x0ad50,0x05b52,0x04b60,0x0a6e6,0x0a4e0,0x0d260,0x0ea65,0x0d530,
        0x05aa0,0x076a3,0x096d0,0x04afb,0x04ad0,0x0a4d0,0x1d0b6,0x0d250,0x0d520,0x0dd45,
        0x0b5a0,0x056d0,0x055b2,0x049b0,0x0a577,0x0a4b0,0x0aa50,0x1b255,0x06d20,0x0ada0,
        0x14b63,0x09370,0x049f8,0x04970,0x064b0,0x168a6,0x0ea50,0x06b20,0x1a6c4,0x0aae0,
        0x0a2e0,0x0d2e3,0x0c960,0x0d557,0x0d4a0,0x0da50,0x05d55,0x056a0,0x0a6d0,0x055d4,
        0x052d0,0x0a9b8,0x0a950,0x0b4a0,0x0b6a6,0x0ad50,0x055a0,0x0aba4,0x0a5b0,0x052b0,
        0x0b273,0x06930,0x07337,0x06aa0,0x0ad50,0x14b55,0x04b60,0x0a570,0x054e4,0x0d160,
        0x0e968,0x0d520,0x0daa0,0x16aa6,0x056d0,0x04ae0,0x0a9d4,0x0a2d0,0x0d150,0x0f252,
        0x0d520
    };

    private static final String[] WEEK = {
        "星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"
    };
    private static final String[] LUNAR_MONTH = {
        "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊"
    };
    private static final String[] CN_NUM = {
        "", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十"
    };

    private lunarCalendar() { }

    /** 待机日期两行：公历+星期 / 农历+节日。 */
    static String[] idleLines(java.util.Date date) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(date == null ? new java.util.Date() : date);
        int year = c.get(java.util.Calendar.YEAR);
        int month = c.get(java.util.Calendar.MONTH) + 1;
        int day = c.get(java.util.Calendar.DAY_OF_MONTH);
        int week = c.get(java.util.Calendar.DAY_OF_WEEK);
        String first = year + "年" + month + "月" + day + "日  " + WEEK[week - 1];

        int[] lunar = lunar(c);
        String second;
        if (lunar == null) {
            second = "农历日期暂不可用";
        } else {
            int lm = lunar[0], ld = lunar[1], leap = lunar[2], last = lunar[3];
            second = "农历" + (leap > 0 ? "闰" : "") + LUNAR_MONTH[lm - 1] + "月" + dayName(ld);
            String festival = last == 1 ? "除夕" : (leap > 0 ? null : lunarFestival(lm, ld));
            if (festival == null) festival = solarFestival(month, day);
            if (festival != null) second += " · " + festival;
        }
        return new String[]{first, second};
    }

    /** @return {农历月, 农历日, 闰月(0=无), 是否腊月最后一天(1/0)} */
    private static int[] lunar(java.util.Calendar c) {
        int year = c.get(java.util.Calendar.YEAR);
        if (year < 1900 || year > 2100) return null;

        java.util.Calendar base = java.util.Calendar.getInstance();
        base.clear();
        base.set(1900, java.util.Calendar.JANUARY, 31, 12, 0, 0);
        java.util.Calendar cur = java.util.Calendar.getInstance();
        cur.clear();
        cur.set(year, c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH), 12, 0, 0);
        int offset = (int) Math.round((cur.getTimeInMillis() - base.getTimeInMillis()) / 86400000.0);
        if (offset < 0) return null;

        int y = 1900;
        int yd = yearDays(y);
        while (y <= 2100 && offset >= yd) {
            offset -= yd;
            y++;
            if (y <= 2100) yd = yearDays(y);
        }
        if (y > 2100) return null;
        int last = offset == yd - 1 ? 1 : 0;
        int leap = leapMonth(y);

        for (int m = 1; m <= 12; m++) {
            if (leap > 0 && m == leap + 1) {
                int ld = leapDays(y);
                if (offset < ld) return new int[]{leap, offset + 1, leap, last};
                offset -= ld;
            }
            int md = monthDays(y, m);
            if (offset < md) return new int[]{m, offset + 1, 0, last};
            offset -= md;
        }
        if (leap == 12) {
            int ld = leapDays(y);
            if (offset < ld) return new int[]{12, offset + 1, 12, last};
        }
        return null;
    }

    private static int leapMonth(int y) {
        return LUNAR_INFO[y - 1900] & 0xF;
    }

    private static int leapDays(int y) {
        return (LUNAR_INFO[y - 1900] & 0x10000) != 0 ? 30 : 29;
    }

    private static int monthDays(int y, int m) {
        return (LUNAR_INFO[y - 1900] & (0x10000 >> m)) != 0 ? 30 : 29;
    }

    private static int yearDays(int y) {
        int total = 348;
        for (int m = 1; m <= 12; m++) total += monthDays(y, m) - 29;
        if (leapMonth(y) > 0) total += leapDays(y);
        return total;
    }

    private static String dayName(int d) {
        if (d <= 10) return "初" + CN_NUM[d];
        if (d < 20) return "十" + CN_NUM[d - 10];
        if (d == 20) return "二十";
        if (d < 30) return "廿" + CN_NUM[d - 20];
        return "三十";
    }

    private static String lunarFestival(int m, int d) {
        switch (m * 100 + d) {
            case 101:  return "春节";
            case 115:  return "元宵节";
            case 202:  return "龙抬头";
            case 505:  return "端午节";
            case 707:  return "七夕";
            case 715:  return "中元节";
            case 815:  return "中秋节";
            case 909:  return "重阳节";
            case 1208: return "腊八节";
            case 1223:
            case 1224: return "小年";
            default:   return null;
        }
    }

    private static String solarFestival(int m, int d) {
        switch (m * 100 + d) {
            case 101:  return "元旦";
            case 214:  return "情人节";
            case 308:  return "妇女节";
            case 312:  return "植树节";
            case 315:  return "消费者权益日";
            case 401:  return "愚人节";
            case 501:  return "劳动节";
            case 504:  return "青年节";
            case 601:  return "儿童节";
            case 701:  return "建党节";
            case 801:  return "建军节";
            case 910:  return "教师节";
            case 1001: return "国庆节";
            case 1031: return "万圣节";
            case 1224: return "平安夜";
            case 1225: return "圣诞节";
            default:   return null;
        }
    }
}
