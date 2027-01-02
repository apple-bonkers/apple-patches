package app.applepatches.extension.amazon;

import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

public final class AmazonRufusFilter {
    private static volatile CachedMethod cachedGetStackName;

    private static final class CachedMethod {
        final Class<?> owner;
        final Method method;

        CachedMethod(Class<?> owner, Method method) {
            this.owner = owner;
            this.method = method;
        }
    }

    private AmazonRufusFilter() {}

    public static void filterTabs(List<?> tabs) {
        if (tabs == null || tabs.isEmpty()) return;
        Iterator<?> it = tabs.iterator();
        while (it.hasNext()) {
            Object tab = it.next();
            if (tab == null) continue;
            String stackName = readStackName(tab);
            if (isRufusStack(stackName)) {
                try {
                    it.remove();
                } catch (UnsupportedOperationException ignored) {
                    return;
                }
            }
        }
    }

    static boolean isRufusStack(String stackName) {
        if (stackName == null || stackName.isEmpty()) return false;
        String lower = stackName.toLowerCase(Locale.US);
        return lower.contains("rufus") || lower.equals("alexa_ai") || lower.equals("alexa");
    }

    private static String readStackName(Object tab) {
        try {
            Class<?> tabClass = tab.getClass();
            CachedMethod cached = cachedGetStackName;
            if (cached == null || cached.owner != tabClass) {
                cached = new CachedMethod(tabClass, tabClass.getMethod("getStackName"));
                cachedGetStackName = cached;
            }
            Object result = cached.method.invoke(tab);
            return result instanceof String ? (String) result : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
