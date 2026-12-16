package org.airdial.radio;

import android.content.Context;
import android.content.res.Configuration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Keep database keys and personal records independent of the display language. */
final class Language {
    static final String[] MODES = {"system", "zh", "en"};
    static String mode(Context context) {
        return context.getSharedPreferences("display", Context.MODE_PRIVATE)
                .getString("language", MODES[0]);
    }

    static void set(Context context, String mode) {
        context.getSharedPreferences("display", Context.MODE_PRIVATE)
                .edit().putString("language", mode).apply();
    }

    static Context wrap(Context context) {
        String mode = mode(context);
        String system = context.getResources().getConfiguration().getLocales().get(0).getLanguage();
        Configuration override = new Configuration();
        override.setLocale("zh".equals(mode.equals("system") ? system : mode)
                ? Locale.SIMPLIFIED_CHINESE : Locale.ENGLISH);
        return context.createConfigurationContext(override);
    }

    private static final Map<String,String> labels = new LinkedHashMap<>();
    static {
        labels.put("全部", "All");
        labels.put("音乐", "Music");
        labels.put("新闻", "News");
        labels.put("交通", "Traffic");
        labels.put("谈话", "Talk");
        labels.put("爵士", "Jazz");
        labels.put("古典", "Classical");
        labels.put("体育", "Sports");
        labels.put("综合", "General");
        labels.put("自定义", "Custom");
        labels.put("音频", "Audio");
        labels.put("中央广播电视总台", "China Media Group");
        labels.put("北京", "Beijing");
        labels.put("上海", "Shanghai");
        labels.put("云南", "Yunnan");
        labels.put("内蒙古", "Inner Mongolia");
        labels.put("台湾", "Taiwan");
        labels.put("吉林", "Jilin");
        labels.put("四川", "Sichuan");
        labels.put("天津", "Tianjin");
        labels.put("宁夏", "Ningxia");
        labels.put("安徽", "Anhui");
        labels.put("山东", "Shandong");
        labels.put("山西", "Shanxi");
        labels.put("广东", "Guangdong");
        labels.put("广西", "Guangxi");
        labels.put("新疆", "Xinjiang");
        labels.put("江苏", "Jiangsu");
        labels.put("江西", "Jiangxi");
        labels.put("河北", "Hebei");
        labels.put("河南", "Henan");
        labels.put("浙江", "Zhejiang");
        labels.put("海南", "Hainan");
        labels.put("湖北", "Hubei");
        labels.put("湖南", "Hunan");
        labels.put("甘肃", "Gansu");
        labels.put("福建", "Fujian");
        labels.put("西藏", "Tibet");
        labels.put("贵州", "Guizhou");
        labels.put("辽宁", "Liaoning");
        labels.put("重庆", "Chongqing");
        labels.put("陕西", "Shaanxi");
        labels.put("青海", "Qinghai");
        labels.put("香港", "Hong Kong");
        labels.put("黑龙江", "Heilongjiang");
    }

    static String display(Context c, String value) {
        Locale locale = c.getResources().getConfiguration().getLocales().get(0);
        return locale.getLanguage().equals("zh") ? value : labels.getOrDefault(value, value);
    }

    static String searchTerm(String value) {
        for (Map.Entry<String,String> entry : labels.entrySet()) {
            if (entry.getValue().equalsIgnoreCase(value)) return entry.getKey();
        }
        return value;
    }

    static String aliases(String value) {
        return value + " " + labels.getOrDefault(value, "");
    }

    static String country(Context c, String code) {
        if (code.isEmpty()) return c.getString(R.string.my_station);
        if (code.equals("ZZ")) return c.getString(R.string.other_region);
        return new Locale("", code).getDisplayCountry(c.getResources().getConfiguration().getLocales().get(0));
    }

    static String region(Context c, Station station) {
        if (station.code.equals("CN") && !station.area.isEmpty()) return display(c, station.area);
        return country(c, station.code);
    }
}
