package com.winlator.galgame;

import android.content.Context;
import android.content.Intent;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;

/**
 * P5 B 路由唤起（Plan Part III §III.3/§III.4 / A4）。
 *
 * 关键事实（已核实）：**无一款 B 播放器提供「传路径即一键启动」的公开 Intent**，
 * 且 Android 11+ scoped storage 会限制直读外部目录。故本类做三件事：
 * <ol>
 *   <li>按引擎解析目标播放器，并按 <b>Tier</b> 分层：
 *       Tier-1 开源（Kirikiroid2 / ONScripter）默认可用；
 *       Tier-2 闭源聚合器（JoiPlay / Tyranor）必须显式开启并同意免责。</li>
 *   <li>{@link #plan} 产出可执行计划（是否已安装 / 是否放行 / 是否需免责 / 需预置的扫描目录）。</li>
 *   <li>{@link #prepareScanDir} 为「扫描固定目录」型播放器（ONScripter / Tyranor）预置游戏副本；
 *       {@link #launch} 仅唤起 App，具体选目录由用户在 App 内完成（RK-04 已知限制）。</li>
 * </ol>
 *
 * 绝不内嵌任何第三方播放器，仅按需唤起（A4）。
 */
public final class NativeRouteLauncher {

    private NativeRouteLauncher() {}

    public static final int TIER_OPEN_SOURCE = 1;   // 开源可信，默认推荐
    public static final int TIER_CLOSED = 2;        // 闭源聚合器，需显式开启 + 免责

    /** 一个原生播放器目标。 */
    public static final class Target {
        public final String id;
        public final String[] packageNames; // 多变体包名（官方/社区重打包包名不同），依次尝试
        public final String displayName;
        public final int tier;
        public final String scanDir;   // 约定扫描目录（相对 /sdcard，可为 null）
        public final String note;

        Target(String id, String packageName, String displayName, int tier, String scanDir, String note) {
            this(id, new String[]{packageName}, displayName, tier, scanDir, note);
        }

        Target(String id, String[] packageNames, String displayName, int tier, String scanDir, String note) {
            this.id = id;
            this.packageNames = packageNames;
            this.displayName = displayName;
            this.tier = tier;
            this.scanDir = scanDir;
            this.note = note;
        }

        /** 首个包名（用于展示/日志）。 */
        public String getPackageName() { return packageNames[0]; }
    }

    public static final Target KIRIKIROID2 = new Target(
            "kirikiroid2",
            new String[]{
                    "org.tvp.kirikiri2",                          // 官方原版
                    "org.github.krkr2",                           // 中文社区版 1.4.4
                    "org.tvp.kirikiri2_yuri_debloated_10309",     // debloat v1.2-pre（yuri 1.4.1，安卓 14）
                    "com.gamein.org.tvp.kirikiri2_free_10309",    // gamein 渠道免费版（真机实测存在）
                    "com.tvp.kirikiri2_sytm_10001"                // sytm 渠道版（真机实测存在）
            },
            "Kirikiroid2", TIER_OPEN_SOURCE, null,
            "在 App 内点选 data.xp3 启动；支持解密");
    public static final Target ONSCRIPTER = new Target(
            "onscripter", "jp.ogapee.onscripter.release", "ONScripter", TIER_OPEN_SOURCE, "ons",
            "需把游戏放 /sdcard/ons/<game>/ 且含 default.ttf");
    public static final Target EASYRPG = new Target(
            "easyrpg", "org.easyrpg.player", "EasyRPG Player", TIER_OPEN_SOURCE, "easyrpg/games",
            "游戏复制到 /sdcard/easyrpg/games/<name>/（RTP 可选放 /sdcard/easyrpg/rtp/）");
    public static final Target PPSSPP = new Target(
            "ppsspp", "org.ppsspp.ppsspp", "PPSSPP", TIER_OPEN_SOURCE, null,
            "ACTION_VIEW 直启游戏镜像（iso/cso/pbp）");
    public static final Target JOIPLAY = new Target(
            "joiplay", "cyou.joiplay", "JoiPlay（需 Ren'Py 插件）", TIER_CLOSED, null,
            "闭源聚合器：App 内 Add Game 选择游戏目录");
    public static final Target TYRANOR = new Target(
            "tyranor", "com.akira.tyranoemu", "Tyranor", TIER_CLOSED, "Tyranor",
            "闭源聚合器：游戏放入 /sdcard/Tyranor/ 后 App 内添加");

    /** 按引擎解析目标播放器；无原生播放器返回 null（只能 A 路由）。 */
    public static Target resolve(EngineDetector.Engine engine) {
        switch (engine) {
            case KIRIKIRI:    return KIRIKIROID2;
            case ONSCRIPTER:  return ONSCRIPTER;
            case RENPY:       return JOIPLAY;
            case TYRANO:      return TYRANOR;
            case ARTEMIS:      return TYRANOR;   // 可走 Tyranor（B），亦可 A
            case RPGMAKER2K:   return EASYRPG;
            case RPGMAKERRGSS: return JOIPLAY;   // XP/VX/VX Ace 插件
            case RPGMAKERMV:   return JOIPLAY;   // MV/MZ 插件
            case WOLFRPG:      return JOIPLAY;   // Wolf 插件
            case PSP:          return PPSSPP;    // ACTION_VIEW 直启镜像
            default:           return null;      // Siglus/YU-RIS/CatSystem2/Unknown → A
        }
    }

    /** 执行计划。 */
    public static final class Plan {
        public final Target target;
        public final boolean installed;
        public final boolean allowed;          // Tier-2 是否已放行
        public final boolean needsDisclaimer;  // 是否需要展示免责
        public final String message;
        public final File scanDir;             // 需预置的扫描目录（可为 null）

        Plan(Target target, boolean installed, boolean allowed, boolean needsDisclaimer,
             String message, File scanDir) {
            this.target = target;
            this.installed = installed;
            this.allowed = allowed;
            this.needsDisclaimer = needsDisclaimer;
            this.message = message;
            this.scanDir = scanDir;
        }

        public boolean ready() {
            return target != null && installed && allowed;
        }
    }

    /**
     * 生成执行计划。
     *
     * @param tier2Enabled 用户在设置里是否已显式开启 Tier-2 闭源播放器（并同意免责）
     */
    public static Plan plan(Context context, EngineDetector.Engine engine, boolean tier2Enabled) {
        Target t = resolve(engine);
        if (t == null) {
            return new Plan(null, false, false, false,
                    "该引擎无原生播放器，请使用 A 路由（Winlator 内核）", null);
        }

        boolean allowed = t.tier == TIER_OPEN_SOURCE || tier2Enabled;
        boolean installed = isInstalled(context, t);
        boolean needsDisclaimer = t.tier == TIER_CLOSED;

        File scanDir = (t.scanDir == null || t.scanDir.isEmpty())
                ? null : new File("/sdcard", t.scanDir);

        String message;
        if (!allowed) {
            message = "Tier-2 闭源播放器（" + t.displayName + "）需在设置中显式开启并同意免责声明";
        }
        else if (!installed) {
            message = "未检测到 " + t.displayName + "，请先安装（" + t.getPackageName() + "）";
        }
        else if (scanDir != null) {
            message = "将把游戏复制到 " + scanDir.getAbsolutePath() + " 后唤起 " + t.displayName;
        }
        else {
            message = "将唤起 " + t.displayName + "，请在 App 内选择游戏目录";
        }

        return new Plan(t, installed, allowed, needsDisclaimer, message, scanDir);
    }

    /** 目标播放器是否已安装。 */
    public static boolean isInstalled(Context context, Target target) {
        if (context == null || target == null) return false;
        try {
            for (String pkg : target.packageNames) {
                if (context.getPackageManager().getLaunchIntentForPackage(pkg) != null) return true;
            }
            return false;
        }
        catch (Exception e) {
            return false;
        }
    }

    /** 目标播放器实际安装的包名（未安装返回 null）。 */
    public static String installedPackage(Context context, Target target) {
        if (context == null || target == null) return null;
        try {
            for (String pkg : target.packageNames) {
                if (context.getPackageManager().getLaunchIntentForPackage(pkg) != null) return pkg;
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** 仅唤起目标 App（无公开一键 Intent，具体加载由用户在 App 内完成）。 */
    public static boolean launch(Context context, Target target) {
        if (context == null || target == null) return false;
        try {
            for (String pkg : target.packageNames) {
                Intent intent = context.getPackageManager().getLaunchIntentForPackage(pkg);
                if (intent == null) continue;
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
                return true;
            }
            return false;
        }
        catch (Exception e) {
            return false;
        }
    }

    /**
     * 用 ACTION_VIEW + FileProvider content URI 直接打开单个游戏文件（PPSSPP 等「传路径即启动」型）。
     * Android 13+ 需要 category DEFAULT 与 MIME（ppsspp#17416 实测）。
     *
     * 第二轮移动端评估 T2：file://（Uri.fromFile）在 Android 7+ 会触发 FileUriExposedException，
     * targetSdk 29+ 直接崩溃；改用已注册的 {@code com.winlator.FileProvider}（res/xml/file_paths.xml
     * 已含 external-path 覆盖外部存储）并授予临时读权限。
     */
    public static boolean launchFile(Context context, Target target, File gameFile) {
        if (context == null || target == null || gameFile == null || !gameFile.isFile()) return false;
        String[] pkgs = target.packageNames;
        for (int i = 0; i < pkgs.length; i++) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setClassName(pkgs[i], pkgs[i] + ".PpssppActivity");
                intent.addCategory(Intent.CATEGORY_DEFAULT);
                intent.setDataAndType(
                        androidx.core.content.FileProvider.getUriForFile(context, "com.winlator.FileProvider", gameFile),
                        "application/octet-stream");
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_NO_HISTORY
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                context.startActivity(intent);
                return true;
            } catch (Exception e) {
                // 该变体无此 Activity → 尝试下一个
            }
        }
        return launch(context, target);
    }

    /**
     * 为「扫描固定目录」型播放器预置游戏副本（ONScripter / Tyranor）。
     *
     * @return 目标目录；未预置返回 null
     */
    public static File prepareScanDir(File gameDir, File scanDir, String gameId) {
        if (gameDir == null || !gameDir.isDirectory() || scanDir == null
                || gameId == null || gameId.isEmpty() || ".".equals(gameId) || "..".equals(gameId)) {
            return null;
        }
        File dst = new File(scanDir, gameId);
        try {
            // Never merge a new copy into a stale partial directory from an earlier failure.
            if (dst.exists() && !com.winlator.core.FileUtils.delete(dst)) return null;
            copyDirectory(gameDir, dst);
            return dst;
        }
        catch (Exception e) {
            com.winlator.core.FileUtils.delete(dst);
            return null;
        }
    }

    private static void copyDirectory(File src, File dst) throws Exception {
        if (com.winlator.core.FileUtils.isSymlink(src)) throw new IOException("拒绝复制符号链接目录: " + src);
        if (!dst.isDirectory() && !dst.mkdirs()) throw new IOException("无法创建 " + dst);
        File[] files = src.listFiles();
        if (files == null) throw new IOException("无法读取目录: " + src);
        for (File f : files) {
            if (com.winlator.core.FileUtils.isSymlink(f)) {
                throw new IOException("拒绝复制符号链接文件: " + f);
            }
            File t = new File(dst, f.getName());
            if (f.isDirectory()) copyDirectory(f, t);
            else copyFile(f, t);
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        if (!src.isFile()) throw new IOException("源文件不可读: " + src);
        try (InputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (dst.length() != src.length()) throw new IOException("复制长度校验失败: " + src);
    }
}
