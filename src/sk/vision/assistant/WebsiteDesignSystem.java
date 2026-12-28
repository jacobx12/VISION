package sk.vision.assistant;

import java.util.Locale;

/**
 * VISION Creative Studio design tokens. This is intentionally local and
 * dependency-free so the Android app can render pages offline.
 */
public final class WebsiteDesignSystem {
    private WebsiteDesignSystem() {}

    public static final class Theme {
        public final String id, label, background, surface, surface2, text,
                muted, accent, accent2, border, headingFont, bodyFont,
                radius, maxWidth;
        Theme(String id, String label, String background, String surface,
              String surface2, String text, String muted, String accent,
              String accent2, String border, String headingFont,
              String bodyFont, String radius, String maxWidth) {
            this.id=id; this.label=label; this.background=background;
            this.surface=surface; this.surface2=surface2; this.text=text;
            this.muted=muted; this.accent=accent; this.accent2=accent2;
            this.border=border; this.headingFont=headingFont;
            this.bodyFont=bodyFont; this.radius=radius; this.maxWidth=maxWidth;
        }
        public String cssVariables() {
            return ":root{--bg:"+background+";--surface:"+surface
                    +";--surface-2:"+surface2+";--text:"+text+";--muted:"+muted
                    +";--accent:"+accent+";--accent-2:"+accent2+";--line:"+border
                    +";--font-display:"+headingFont+";--font-body:"+bodyFont
                    +";--radius:"+radius+";--max-width:"+maxWidth+";}\n"+StudioArtDirector.css(id);
        }
    }

    private static final Theme ITALIAN_EDITORIAL = new Theme(
            "italian-editorial", "Italian Editorial", "#10100e", "#191916",
            "#24231e", "#f6f1e8", "#b9b1a3", "#d8a85c", "#f0d7a2",
            "rgba(246,241,232,.15)", "Georgia, 'Times New Roman', serif",
            "Arial, Helvetica, sans-serif", "28px", "1180px");
    private static final Theme LUXURY_MINIMAL = new Theme(
            "luxury-minimal", "Luxury Minimal", "#f5f1e9", "#fffdf9",
            "#ebe4d8", "#201d19", "#777067", "#9b7041", "#cbb28e",
            "rgba(32,29,25,.14)", "Georgia, 'Times New Roman', serif",
            "Arial, Helvetica, sans-serif", "8px", "1200px");
    private static final Theme MODERN_BISTRO = new Theme(
            "modern-bistro", "Modern Bistro", "#101b19", "#172522",
            "#20332e", "#f1f3eb", "#aab8ad", "#d7ad64", "#a8c6a0",
            "rgba(241,243,235,.16)", "Georgia, 'Times New Roman', serif",
            "Arial, Helvetica, sans-serif", "20px", "1160px");
    private static final Theme STUDIO_BOLD = new Theme(
            "studio-bold", "Studio Bold", "#101116", "#1b1d26",
            "#252936", "#f4f5f7", "#aeb4c2", "#9d8cff", "#59d7d0",
            "rgba(244,245,247,.15)", "Arial, Helvetica, sans-serif",
            "Arial, Helvetica, sans-serif", "18px", "1200px");

    public static Theme forBusiness(String type, String styleId) {
        String id = styleId == null ? "" : styleId.trim().toLowerCase(Locale.ROOT);
        if ("italian-editorial".equals(id)) return ITALIAN_EDITORIAL;
        if ("luxury-minimal".equals(id)) return LUXURY_MINIMAL;
        if ("modern-bistro".equals(id)) return MODERN_BISTRO;
        if ("studio-bold".equals(id)) return STUDIO_BOLD;
        String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
        if (StudioComponents.lodging(t) || t.contains("portfolio") || t.contains("luxury"))
            return LUXURY_MINIMAL;
        if (StudioComponents.food(t))
            return ITALIAN_EDITORIAL;
        return STUDIO_BOLD;
    }

    public static String[] availableStyles() {
        return new String[]{ITALIAN_EDITORIAL.id, LUXURY_MINIMAL.id,
                MODERN_BISTRO.id, STUDIO_BOLD.id};
    }
}
