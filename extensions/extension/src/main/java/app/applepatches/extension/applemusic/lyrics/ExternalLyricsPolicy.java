package app.applepatches.extension.applemusic.lyrics;

/**
 * Pure-Java provider routing policy separating Local LRC files, LRCLIB, and lrc.red lyrics.
 *
 * <p>Guarantees that disabling or omitting a provider never schedules or triggers lookups for it.
 */
final class ExternalLyricsPolicy {

    enum Scope { ALL_TRACKS, PREDETERMINED, NATIVE_ONLY }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    static boolean isPredeterminedTrackEligible(
            boolean localEnabled, boolean lrclibEnabled, boolean folderConfigured,
            LrclibModels.OverrideMode mode, long pinnedId, boolean localFileExists) {
        return isPredeterminedTrackEligible(
                localEnabled, lrclibEnabled, false, folderConfigured, mode, pinnedId, "", localFileExists);
    }

    static boolean isPredeterminedTrackEligible(
            boolean localEnabled, boolean lrclibEnabled, boolean lrcRedEnabled, boolean folderConfigured,
            LrclibModels.OverrideMode mode, long pinnedId, String pinnedIsrc, boolean localFileExists) {
        if (mode == null) return false;
        switch (mode) {
            case FORCE_LOCAL_LRC: return localEnabled && localFileExists;
            case FORCE_LRCLIB_ID: return lrclibEnabled && pinnedId > 0;
            case FORCE_LRCLIB_AUTO: return lrclibEnabled;
            case FORCE_LRC_RED_ISRC: return lrcRedEnabled && hasText(pinnedIsrc);
            case FORCE_LRC_RED_AUTO: return lrcRedEnabled;
            case FORCE_EXTERNAL_AUTO: return (localEnabled && folderConfigured) || lrclibEnabled || lrcRedEnabled;
            default: return false;
        }
    }

    static boolean allowsLrclibLookup(boolean predeterminedOnly, boolean localEnabled,
            LrclibModels.TrackOverride assignment, long requestedId) {
        return allowsOnlineLookup(predeterminedOnly, localEnabled, true, false, assignment, requestedId, "");
    }

    static boolean allowsOnlineLookup(boolean predeterminedOnly, boolean localEnabled,
            boolean lrclibEnabled, boolean lrcRedEnabled,
            LrclibModels.TrackOverride assignment, long requestedId, String requestedIsrc) {
        LrclibModels.OverrideMode mode = effectiveOverrideMode(
                assignment == null ? null : assignment.mode,
                assignment == null ? -1L : assignment.lrclibId,
                assignment == null ? "" : assignment.lrcRedIsrc,
                localEnabled,
                lrclibEnabled,
                lrcRedEnabled);
        if (requestedId > 0L) {
            return mode == LrclibModels.OverrideMode.FORCE_LRCLIB_ID
                    && assignment != null && assignment.lrclibId == requestedId;
        }
        if (hasText(requestedIsrc)) {
            return mode == LrclibModels.OverrideMode.FORCE_LRC_RED_ISRC
                    && assignment != null && requestedIsrc.trim().equalsIgnoreCase(assignment.lrcRedIsrc);
        }
        return mode == LrclibModels.OverrideMode.FORCE_EXTERNAL_AUTO
                || mode == LrclibModels.OverrideMode.FORCE_LRCLIB_AUTO
                || mode == LrclibModels.OverrideMode.FORCE_LRC_RED_AUTO
                || (!predeterminedOnly && mode == LrclibModels.OverrideMode.AUTO);
    }

    static LrclibModels.OverrideMode selectedSourceSheetMode(LrclibModels.TrackOverride assignment,
            boolean localEnabled, boolean lrclibEnabled) {
        return selectedSourceSheetMode(assignment, localEnabled, lrclibEnabled, false);
    }

    static LrclibModels.OverrideMode selectedSourceSheetMode(LrclibModels.TrackOverride assignment,
            boolean localEnabled, boolean lrclibEnabled, boolean lrcRedEnabled) {
        if (assignment == null) return LrclibModels.OverrideMode.AUTO;
        if (assignment.mode == LrclibModels.OverrideMode.FORCE_EXTERNAL_AUTO) return assignment.mode;
        return effectiveOverrideMode(
                assignment.mode, assignment.lrclibId, assignment.lrcRedIsrc,
                localEnabled, lrclibEnabled, lrcRedEnabled);
    }

    static boolean shouldShowPlaybackExternalUi(boolean anyExternalEnabled, boolean predeterminedOnly) {
        return anyExternalEnabled && !predeterminedOnly;
    }

    enum LoadAction {
        NATIVE_LOAD,
        LOAD_PER_SONG_LOCAL,
        FETCH_LOCAL_FOLDER,
        FETCH_PINNED_LRCLIB,
        FETCH_AUTO_LRCLIB,
        FETCH_PINNED_LRC_RED,
        FETCH_AUTO_LRC_RED,
        EMIT_NONE
    }

    static final class LoadDecision {
        final LoadAction action;
        final boolean markLoadingLocal;
        final boolean markLoadingLrclib;
        final boolean fallbackToLrclibOnFolderMiss;
        final boolean fallbackToOfficialOnMiss;
        final boolean markNoneOnNative;

        LoadDecision(
                LoadAction action,
                boolean markLoadingLocal,
                boolean markLoadingLrclib,
                boolean fallbackToLrclibOnFolderMiss,
                boolean fallbackToOfficialOnMiss,
                boolean markNoneOnNative) {
            this.action = action;
            this.markLoadingLocal = markLoadingLocal;
            this.markLoadingLrclib = markLoadingLrclib;
            this.fallbackToLrclibOnFolderMiss = fallbackToLrclibOnFolderMiss;
            this.fallbackToOfficialOnMiss = fallbackToOfficialOnMiss;
            this.markNoneOnNative = markNoneOnNative;
        }
    }

    enum NativeFallbackAction {
        KEEP_NATIVE,
        DROP_STALE_NATIVE,
        FETCH_LOCAL_FOLDER,
        FETCH_AUTO_LRCLIB
    }

    static final class NativeFallbackDecision {
        final NativeFallbackAction action;
        final boolean requireSynced;
        final boolean continueToLrclibOnFolderMiss;

        NativeFallbackDecision(
                NativeFallbackAction action,
                boolean requireSynced,
                boolean continueToLrclibOnFolderMiss) {
            this.action = action;
            this.requireSynced = requireSynced;
            this.continueToLrclibOnFolderMiss = continueToLrclibOnFolderMiss;
        }
    }

    static final class PrefetchDecision {
        final boolean checkLocalFile;
        final boolean checkLocalFolder;
        final boolean requireSyncedLocal;
        final boolean checkLrclib;
        final long pinnedId;
        final String pinnedIsrc;
        final boolean requireSyncedLrclib;
        final boolean fallbackToOfficialOnMiss;

        PrefetchDecision(
                boolean checkLocalFile,
                boolean checkLocalFolder,
                boolean requireSyncedLocal,
                boolean checkLrclib,
                long pinnedId,
                boolean requireSyncedLrclib,
                boolean fallbackToOfficialOnMiss) {
            this(checkLocalFile, checkLocalFolder, requireSyncedLocal, checkLrclib,
                    pinnedId, "", requireSyncedLrclib, fallbackToOfficialOnMiss);
        }

        PrefetchDecision(
                boolean checkLocalFile,
                boolean checkLocalFolder,
                boolean requireSyncedLocal,
                boolean checkLrclib,
                long pinnedId,
                String pinnedIsrc,
                boolean requireSyncedLrclib,
                boolean fallbackToOfficialOnMiss) {
            this.checkLocalFile = checkLocalFile;
            this.checkLocalFolder = checkLocalFolder;
            this.requireSyncedLocal = requireSyncedLocal;
            this.checkLrclib = checkLrclib;
            this.pinnedId = pinnedId;
            this.pinnedIsrc = pinnedIsrc == null ? "" : pinnedIsrc.trim();
            this.requireSyncedLrclib = requireSyncedLrclib;
            this.fallbackToOfficialOnMiss = fallbackToOfficialOnMiss;
        }
    }

    private ExternalLyricsPolicy() {}

    /**
     * Resolves a stored per-song override against currently enabled providers.
     * Overrides targeting a disabled provider safely degrade to {@link LrclibModels.OverrideMode#AUTO}
     * without deleting the stored override.
     */
    static LrclibModels.OverrideMode effectiveOverrideMode(
            LrclibModels.OverrideMode rawMode,
            long pinnedLrclibId,
            boolean localEnabled,
            boolean lrclibEnabled) {
        return effectiveOverrideMode(rawMode, pinnedLrclibId, "", localEnabled, lrclibEnabled, false);
    }

    static LrclibModels.OverrideMode effectiveOverrideMode(
            LrclibModels.OverrideMode rawMode,
            long pinnedLrclibId,
            String pinnedIsrc,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean lrcRedEnabled) {
        if (rawMode == null) return LrclibModels.OverrideMode.AUTO;
        switch (rawMode) {
            case FORCE_LOCAL_LRC:
                return localEnabled ? LrclibModels.OverrideMode.FORCE_LOCAL_LRC : LrclibModels.OverrideMode.AUTO;
            case FORCE_LRCLIB_AUTO:
                return lrclibEnabled ? LrclibModels.OverrideMode.FORCE_LRCLIB_AUTO : LrclibModels.OverrideMode.AUTO;
            case FORCE_LRCLIB_ID:
                return (lrclibEnabled && pinnedLrclibId > 0L)
                        ? LrclibModels.OverrideMode.FORCE_LRCLIB_ID
                        : LrclibModels.OverrideMode.AUTO;
            case FORCE_LRC_RED_AUTO:
                return lrcRedEnabled ? LrclibModels.OverrideMode.FORCE_LRC_RED_AUTO : LrclibModels.OverrideMode.AUTO;
            case FORCE_LRC_RED_ISRC:
                return (lrcRedEnabled && hasText(pinnedIsrc))
                        ? LrclibModels.OverrideMode.FORCE_LRC_RED_ISRC
                        : LrclibModels.OverrideMode.AUTO;
            case FORCE_EXTERNAL_AUTO:
                return (localEnabled || lrclibEnabled || lrcRedEnabled) ? rawMode : LrclibModels.OverrideMode.AUTO;
            case FORCE_OFFICIAL:
                return LrclibModels.OverrideMode.FORCE_OFFICIAL;
            case AUTO:
            default:
                return LrclibModels.OverrideMode.AUTO;
        }
    }

    static boolean shouldEnableLyricsButton(
            Scope scope,
            boolean nativeResult,
            boolean localEnabled,
            boolean lrclibEnabled,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId) {
        return shouldEnableLyricsButton(
                scope, nativeResult, localEnabled, lrclibEnabled, false, rawOverrideMode, pinnedLrclibId, "");
    }

    static boolean shouldEnableLyricsButton(
            Scope scope,
            boolean nativeResult,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean lrcRedEnabled,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            String pinnedIsrc) {
        if (scope != Scope.ALL_TRACKS) return nativeResult || scope == Scope.PREDETERMINED;
        if (!localEnabled && !lrclibEnabled && !lrcRedEnabled) return nativeResult;
        if (nativeResult) return true;
        LrclibModels.OverrideMode effective =
                effectiveOverrideMode(rawOverrideMode, pinnedLrclibId, pinnedIsrc, localEnabled, lrclibEnabled, lrcRedEnabled);
        return effective != LrclibModels.OverrideMode.FORCE_OFFICIAL;
    }

    static boolean shouldTryCustomLyricsFirst(
            Scope scope,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean folderConfigured,
            LrclibModels.LocalLrcPriority localPriority,
            LrclibModels.FallbackMode lrclibMode,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            boolean bypassExternal,
            boolean bypassLocalFolder) {
        return shouldTryCustomLyricsFirst(
                scope, localEnabled, lrclibEnabled, false, folderConfigured, localPriority, lrclibMode,
                rawOverrideMode, pinnedLrclibId, "", bypassExternal, bypassLocalFolder);
    }

    static boolean shouldTryCustomLyricsFirst(
            Scope scope,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean lrcRedEnabled,
            boolean folderConfigured,
            LrclibModels.LocalLrcPriority localPriority,
            LrclibModels.FallbackMode lrclibMode,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            String pinnedIsrc,
            boolean bypassExternal,
            boolean bypassLocalFolder) {
        boolean anyOnline = lrclibEnabled || lrcRedEnabled;
        boolean anyEnabled = localEnabled || anyOnline;
        if (scope == Scope.NATIVE_ONLY || !anyEnabled || bypassExternal) return true;

        LrclibModels.LocalLrcPriority prio =
                localPriority == null ? LrclibModels.LocalLrcPriority.PREFER_LOCAL : localPriority;
        LrclibModels.FallbackMode mode =
                lrclibMode == null ? LrclibModels.FallbackMode.MISSING_AND_UNSYNCED : lrclibMode;
        LrclibModels.OverrideMode ovMode =
                effectiveOverrideMode(rawOverrideMode, pinnedLrclibId, pinnedIsrc, localEnabled, lrclibEnabled, lrcRedEnabled);

        if (ovMode == LrclibModels.OverrideMode.FORCE_OFFICIAL) return true;
        if (ovMode != LrclibModels.OverrideMode.AUTO && ovMode != LrclibModels.OverrideMode.FORCE_EXTERNAL_AUTO) return false;

        boolean hasLocalFolder = localEnabled && !bypassLocalFolder && folderConfigured;
        boolean preferLocalFolderNow = hasLocalFolder && prio == LrclibModels.LocalLrcPriority.PREFER_LOCAL;
        boolean preferOnlineNow = (lrclibEnabled && mode == LrclibModels.FallbackMode.PREFER_LRCLIB)
                || (lrcRedEnabled && mode == LrclibModels.FallbackMode.PREFER_LRC_RED);
        return !preferLocalFolderNow && !preferOnlineNow;
    }

    static LoadDecision decideOnLoad(
            Scope scope,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean folderConfigured,
            LrclibModels.LocalLrcPriority localPriority,
            LrclibModels.FallbackMode lrclibMode,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            boolean hasOfficial,
            boolean hasCustom,
            boolean bypassExternal,
            boolean bypassLocalFolder) {
        return decideOnLoad(
                scope, localEnabled, lrclibEnabled, false, folderConfigured, localPriority, lrclibMode,
                rawOverrideMode, pinnedLrclibId, "", hasOfficial, hasCustom, bypassExternal, bypassLocalFolder);
    }

    static LoadDecision decideOnLoad(
            Scope scope,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean lrcRedEnabled,
            boolean folderConfigured,
            LrclibModels.LocalLrcPriority localPriority,
            LrclibModels.FallbackMode lrclibMode,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            String pinnedIsrc,
            boolean hasOfficial,
            boolean hasCustom,
            boolean bypassExternal,
            boolean bypassLocalFolder) {
        boolean anyOnline = lrclibEnabled || lrcRedEnabled;
        if (scope == Scope.NATIVE_ONLY || (!localEnabled && !anyOnline) || bypassExternal) {
            return new LoadDecision(LoadAction.NATIVE_LOAD, false, false, false, false, !hasOfficial && !hasCustom);
        }

        LrclibModels.LocalLrcPriority prio =
                localPriority == null ? LrclibModels.LocalLrcPriority.PREFER_LOCAL : localPriority;
        LrclibModels.FallbackMode mode =
                lrclibMode == null ? LrclibModels.FallbackMode.MISSING_AND_UNSYNCED : lrclibMode;
        LrclibModels.OverrideMode ovMode =
                effectiveOverrideMode(rawOverrideMode, pinnedLrclibId, pinnedIsrc, localEnabled, lrclibEnabled, lrcRedEnabled);

        boolean fallbackToNative = scope == Scope.PREDETERMINED && (hasOfficial || hasCustom);
        if (ovMode == LrclibModels.OverrideMode.FORCE_LOCAL_LRC) {
            return new LoadDecision(LoadAction.LOAD_PER_SONG_LOCAL, false, false, false, fallbackToNative, false);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_OFFICIAL) {
            return new LoadDecision(LoadAction.NATIVE_LOAD, false, false, false, false, !hasOfficial && !hasCustom);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_LRCLIB_ID) {
            return new LoadDecision(LoadAction.FETCH_PINNED_LRCLIB, false, true, false, fallbackToNative, false);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_LRCLIB_AUTO) {
            return new LoadDecision(LoadAction.FETCH_AUTO_LRCLIB, false, true, false, fallbackToNative, false);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_LRC_RED_ISRC) {
            return new LoadDecision(LoadAction.FETCH_PINNED_LRC_RED, false, true, false, fallbackToNative, false);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_LRC_RED_AUTO) {
            return new LoadDecision(LoadAction.FETCH_AUTO_LRC_RED, false, true, false, fallbackToNative, false);
        }

        // AUTO mode:
        boolean hasLocalFolder = localEnabled && !bypassLocalFolder && folderConfigured;
        boolean preferLocalFolderNow = hasLocalFolder && prio == LrclibModels.LocalLrcPriority.PREFER_LOCAL;
        boolean noNative = !hasOfficial && !hasCustom;
        boolean preferLrclib = lrclibEnabled && mode == LrclibModels.FallbackMode.PREFER_LRCLIB;
        boolean preferLrcRed = lrcRedEnabled && mode == LrclibModels.FallbackMode.PREFER_LRC_RED;

        if (preferLocalFolderNow) {
            boolean fallbackToOnline = anyOnline && (noNative || preferLrclib || preferLrcRed);
            return new LoadDecision(
                    LoadAction.FETCH_LOCAL_FOLDER,
                    noNative,
                    false,
                    fallbackToOnline,
                    !noNative,
                    false);
        }

        if (noNative) {
            if (hasLocalFolder) {
                return new LoadDecision(
                        LoadAction.FETCH_LOCAL_FOLDER,
                        true,
                        false,
                        anyOnline,
                        false,
                        false);
            }
            if (anyOnline) {
                LoadAction onlineAction = preferLrcRed ? LoadAction.FETCH_AUTO_LRC_RED : LoadAction.FETCH_AUTO_LRCLIB;
                return new LoadDecision(onlineAction, false, true, false, false, false);
            }
            return new LoadDecision(
                    scope == Scope.PREDETERMINED ? LoadAction.NATIVE_LOAD : LoadAction.EMIT_NONE,
                    false, false, false, false, scope == Scope.PREDETERMINED);
        }

        if (preferLrcRed) {
            return new LoadDecision(LoadAction.FETCH_AUTO_LRC_RED, false, true, false, true, false);
        }
        if (preferLrclib) {
            return new LoadDecision(LoadAction.FETCH_AUTO_LRCLIB, false, true, false, true, false);
        }

        return new LoadDecision(LoadAction.NATIVE_LOAD, false, false, false, fallbackToNative, false);
    }

    static NativeFallbackDecision decideOnNativeResult(
            Scope scope,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean folderConfigured,
            LrclibModels.LocalLrcPriority localPriority,
            LrclibModels.FallbackMode lrclibMode,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            boolean hasNativeSongInfo,
            long nativeTiming,
            boolean blockLrclibSyncedUpgradeForOfficialReading) {
        return decideOnNativeResult(
                scope, localEnabled, lrclibEnabled, false, folderConfigured, localPriority, lrclibMode,
                rawOverrideMode, pinnedLrclibId, "", hasNativeSongInfo, nativeTiming,
                blockLrclibSyncedUpgradeForOfficialReading);
    }

    static NativeFallbackDecision decideOnNativeResult(
            Scope scope,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean lrcRedEnabled,
            boolean folderConfigured,
            LrclibModels.LocalLrcPriority localPriority,
            LrclibModels.FallbackMode lrclibMode,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            String pinnedIsrc,
            boolean hasNativeSongInfo,
            long nativeTiming,
            boolean blockLrclibSyncedUpgradeForOfficialReading) {
        boolean anyOnline = lrclibEnabled || lrcRedEnabled;
        if (scope == Scope.NATIVE_ONLY || (!localEnabled && !anyOnline)) {
            return new NativeFallbackDecision(NativeFallbackAction.KEEP_NATIVE, false, false);
        }

        LrclibModels.LocalLrcPriority prio =
                localPriority == null ? LrclibModels.LocalLrcPriority.PREFER_LOCAL : localPriority;
        LrclibModels.FallbackMode mode =
                lrclibMode == null ? LrclibModels.FallbackMode.MISSING_AND_UNSYNCED : lrclibMode;
        LrclibModels.OverrideMode ovMode =
                effectiveOverrideMode(rawOverrideMode, pinnedLrclibId, pinnedIsrc, localEnabled, lrclibEnabled, lrcRedEnabled);

        if (ovMode == LrclibModels.OverrideMode.FORCE_OFFICIAL) {
            return new NativeFallbackDecision(NativeFallbackAction.KEEP_NATIVE, false, false);
        }
        if (ovMode != LrclibModels.OverrideMode.AUTO && ovMode != LrclibModels.OverrideMode.FORCE_EXTERNAL_AUTO) {
            // An explicit Local LRC, LRCLIB, or lrc.red override is active; drop stale native results.
            return new NativeFallbackDecision(NativeFallbackAction.DROP_STALE_NATIVE, false, false);
        }
        if ((lrclibEnabled && mode == LrclibModels.FallbackMode.PREFER_LRCLIB)
                || (lrcRedEnabled && mode == LrclibModels.FallbackMode.PREFER_LRC_RED)) {
            // Reached here via official fallback after online lookup missed.
            return new NativeFallbackDecision(NativeFallbackAction.KEEP_NATIVE, false, false);
        }

        boolean hasLocalFolder = localEnabled && folderConfigured;

        if (!hasNativeSongInfo) {
            boolean tryLocal = hasLocalFolder && prio != LrclibModels.LocalLrcPriority.PREFER_LOCAL;
            if (tryLocal) {
                return new NativeFallbackDecision(NativeFallbackAction.FETCH_LOCAL_FOLDER, false, anyOnline);
            }
            if (anyOnline) {
                return new NativeFallbackDecision(NativeFallbackAction.FETCH_AUTO_LRCLIB, false, false);
            }
            return new NativeFallbackDecision(NativeFallbackAction.KEEP_NATIVE, false, false);
        }

        boolean tryLocalSyncedUpgrade = nativeTiming == 0L
                && hasLocalFolder
                && prio == LrclibModels.LocalLrcPriority.MISSING_AND_UNSYNCED;
        boolean onlineWantsSyncedUpgrade = mode == LrclibModels.FallbackMode.MISSING_AND_UNSYNCED
                || mode == LrclibModels.FallbackMode.PREFER_SYNCED_OFFICIAL;
        boolean tryOnlineSyncedUpgrade = nativeTiming == 0L
                && anyOnline
                && onlineWantsSyncedUpgrade
                && !blockLrclibSyncedUpgradeForOfficialReading;

        if (tryLocalSyncedUpgrade) {
            return new NativeFallbackDecision(
                    NativeFallbackAction.FETCH_LOCAL_FOLDER, true, tryOnlineSyncedUpgrade);
        }
        if (tryOnlineSyncedUpgrade) {
            return new NativeFallbackDecision(NativeFallbackAction.FETCH_AUTO_LRCLIB, true, false);
        }
        return new NativeFallbackDecision(NativeFallbackAction.KEEP_NATIVE, false, false);
    }

    static PrefetchDecision computePrefetchPlan(
            Scope scope,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean titleEmpty,
            boolean folderConfigured,
            LrclibModels.LocalLrcPriority localPriority,
            LrclibModels.FallbackMode lrclibMode,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            boolean hasOfficial,
            boolean hasCustom,
            boolean hasTimeSynced) {
        return computePrefetchPlan(
                scope, localEnabled, lrclibEnabled, false, titleEmpty, folderConfigured, localPriority, lrclibMode,
                rawOverrideMode, pinnedLrclibId, "", hasOfficial, hasCustom, hasTimeSynced);
    }

    static PrefetchDecision computePrefetchPlan(
            Scope scope,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean lrcRedEnabled,
            boolean titleEmpty,
            boolean folderConfigured,
            LrclibModels.LocalLrcPriority localPriority,
            LrclibModels.FallbackMode lrclibMode,
            LrclibModels.OverrideMode rawOverrideMode,
            long pinnedLrclibId,
            String pinnedIsrc,
            boolean hasOfficial,
            boolean hasCustom,
            boolean hasTimeSynced) {
        boolean anyOnline = lrclibEnabled || lrcRedEnabled;
        if (scope == Scope.NATIVE_ONLY || (!localEnabled && !anyOnline) || titleEmpty) return null;

        LrclibModels.LocalLrcPriority prio =
                localPriority == null ? LrclibModels.LocalLrcPriority.PREFER_LOCAL : localPriority;
        LrclibModels.FallbackMode mode =
                lrclibMode == null ? LrclibModels.FallbackMode.MISSING_AND_UNSYNCED : lrclibMode;
        LrclibModels.OverrideMode ovMode =
                effectiveOverrideMode(rawOverrideMode, pinnedLrclibId, pinnedIsrc, localEnabled, lrclibEnabled, lrcRedEnabled);

        boolean fallbackToNative = scope == Scope.PREDETERMINED && (hasOfficial || hasCustom);
        if (ovMode == LrclibModels.OverrideMode.FORCE_LOCAL_LRC) {
            return new PrefetchDecision(true, false, false, false, -1L, "", false, fallbackToNative);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_OFFICIAL) {
            return null;
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_LRCLIB_ID) {
            return new PrefetchDecision(false, false, false, true, pinnedLrclibId, "", false, fallbackToNative);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_LRCLIB_AUTO) {
            return new PrefetchDecision(false, false, false, true, -1L, "", false, fallbackToNative);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_LRC_RED_ISRC) {
            return new PrefetchDecision(false, false, false, true, -1L, pinnedIsrc, false, fallbackToNative);
        }
        if (ovMode == LrclibModels.OverrideMode.FORCE_LRC_RED_AUTO) {
            return new PrefetchDecision(false, false, false, true, -1L, "", false, fallbackToNative);
        }

        boolean hasOfficialOrCustom = hasOfficial || hasCustom;
        boolean checkFolder = false;
        boolean requireSyncedLocal = false;
        if (localEnabled && folderConfigured) {
            if (prio == LrclibModels.LocalLrcPriority.PREFER_LOCAL || !hasOfficialOrCustom) {
                checkFolder = true;
            } else if (prio == LrclibModels.LocalLrcPriority.MISSING_AND_UNSYNCED
                    && hasOfficial && !hasCustom && !hasTimeSynced) {
                checkFolder = true;
                requireSyncedLocal = true;
            }
        }

        boolean checkOnline = false;
        boolean requireSyncedOnline = false;
        boolean fallbackToOfficial = hasOfficialOrCustom;
        if (anyOnline) {
            boolean preferOnline = (lrclibEnabled && mode == LrclibModels.FallbackMode.PREFER_LRCLIB)
                    || (lrcRedEnabled && mode == LrclibModels.FallbackMode.PREFER_LRC_RED);
            boolean syncedUpgrade = mode == LrclibModels.FallbackMode.MISSING_AND_UNSYNCED
                    || mode == LrclibModels.FallbackMode.PREFER_SYNCED_OFFICIAL;
            if (!hasOfficialOrCustom) {
                checkOnline = true;
                fallbackToOfficial = false;
            } else if (preferOnline) {
                checkOnline = true;
            } else if (syncedUpgrade && hasOfficial && !hasCustom && !hasTimeSynced) {
                checkOnline = true;
                requireSyncedOnline = true;
            }
        }

        if (!checkFolder && !checkOnline) return null;
        return new PrefetchDecision(
                false, checkFolder, requireSyncedLocal, checkOnline, -1L, "", requireSyncedOnline, fallbackToOfficial);
    }

    static boolean shouldKeepControlsVisible(
            boolean predeterminedOnly,
            boolean localEnabled,
            boolean lrclibEnabled,
            LrclibModels.LyricsSource source,
            boolean hasOfficial,
            boolean hasCustom) {
        if (!shouldShowPlaybackExternalUi(localEnabled || lrclibEnabled, predeterminedOnly)) return false;
        if (source == null || source == LrclibModels.LyricsSource.UNKNOWN) {
            return !hasOfficial && !hasCustom;
        }
        return source == LrclibModels.LyricsSource.NONE
                || source == LrclibModels.LyricsSource.LRCLIB_INSTRUMENTAL
                || source.isLoading();
    }

    static String resolveNotFoundMessageKey(boolean localEnabled, boolean lrclibEnabled) {
        return resolveNotFoundMessageKey(localEnabled, lrclibEnabled, false);
    }

    static String resolveNotFoundMessageKey(boolean localEnabled, boolean lrclibEnabled, boolean lrcRedEnabled) {
        boolean anyOnline = lrclibEnabled || lrcRedEnabled;
        if (anyOnline && localEnabled) {
            if (lrclibEnabled && lrcRedEnabled) return "not_found_message_external";
            if (lrcRedEnabled) return "not_found_message_lrc_red_and_local";
            return "not_found_message";
        }
        if (lrclibEnabled && lrcRedEnabled) return "not_found_message_online_only";
        if (lrcRedEnabled) return "not_found_message_lrc_red_only";
        if (lrclibEnabled) return "not_found_message_lrclib_only";
        return "not_found_message_local_only";
    }

    static String resolveEmptyPillKey(boolean localEnabled, boolean lrclibEnabled) {
        return resolveEmptyPillKey(localEnabled, lrclibEnabled, false);
    }

    static String resolveEmptyPillKey(boolean localEnabled, boolean lrclibEnabled, boolean lrcRedEnabled) {
        if (lrclibEnabled && lrcRedEnabled) return "pill_search_online";
        if (lrcRedEnabled) return "pill_search_lrc_red";
        if (lrclibEnabled) return "pill_search";
        return "pill_add_local";
    }

    static boolean isOverrideVisibleForInstalledPatches(
            LrclibModels.TrackOverride ov,
            boolean hasLocalPatch,
            boolean hasLrclibPatch) {
        return isOverrideVisibleForInstalledPatches(ov, hasLocalPatch, hasLrclibPatch, false);
    }

    static boolean isOverrideVisibleForInstalledPatches(
            LrclibModels.TrackOverride ov,
            boolean hasLocalPatch,
            boolean hasLrclibPatch,
            boolean hasLrcRedPatch) {
        if (ov == null || ov.isEmpty()) return false;
        LrclibModels.OverrideMode eff =
                effectiveOverrideMode(ov.mode, ov.lrclibId, ov.lrcRedIsrc, hasLocalPatch, hasLrclibPatch, hasLrcRedPatch);
        if (eff != LrclibModels.OverrideMode.AUTO) return true;
        return ov.offsetMs != 0;
    }

    static boolean isStateFromEnabledProvider(
            LrclibModels.LyricsSource source,
            boolean localEnabled,
            boolean lrclibEnabled) {
        return isStateFromEnabledProvider(source, localEnabled, lrclibEnabled, lrclibEnabled);
    }

    static boolean isStateFromEnabledProvider(
            LrclibModels.LyricsSource source,
            boolean localEnabled,
            boolean lrclibEnabled,
            boolean lrcRedEnabled) {
        if (source == null) return true;
        if (source.isLocal() || source == LrclibModels.LyricsSource.LOADING_LOCAL) {
            return localEnabled;
        }
        if (source.isLrcRed()) {
            return lrcRedEnabled;
        }
        if (source.isLrclib()) {
            return lrclibEnabled;
        }
        if (source == LrclibModels.LyricsSource.LOADING_LRCLIB) {
            return lrclibEnabled || lrcRedEnabled;
        }
        return true;
    }
}
