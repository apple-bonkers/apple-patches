package app.applepatches.extension.amazon;

import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.List;

public final class AmazonRufusFilter {
    private AmazonRufusFilter() {}

    public static void filterTabs(List<?> tabs) {
        if (tabs == null || tabs.isEmpty()) return;
        Iterator<?> it = tabs.iterator();
        while (it.hasNext()) {
            Object tab = it.next();
            if (tab == null) continue;
            String stackName = readStackName(tab);
            if (isRufusStack(stackName)) {
                it.remove();
            }
        }
    }

    static boolean isRufusStack(String stackName) {
        if (stackName == null || stackName.isEmpty()) return false;
        String lower = stackName.toLowerCase();
        return lower.contains("rufus") || lower.equals("alexa_ai") || lower.equals("alexa");
    }

    private static String readStackName(Object tab) {
        try {
            Method m = tab.getClass().getMethod("getStackName");
            Object result = m.invoke(tab);
            return result instanceof String ? (String) result : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
