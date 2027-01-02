package app.applepatches.extension.applemusic.menus;

import app.applepatches.extension.applemusic.shared.NavigationTabHelper;

import android.view.View;

import java.util.List;

public final class BottomBarWidth {
    private BottomBarWidth() {}

    public static void update(View bar, List<?> original, List<?> visible, Integer limit) {
        NavigationTabHelper.fitVisibleTabs(bar, Math.min(limit, original.size()), Math.min(limit, visible.size()));
    }
}
