package sk.vision.assistant;

/** Offline composition rules. Only fixed CSS leaves this module. */
public final class StudioArtDirector {
    private StudioArtDirector() {}
    public static String css(String style) {
        String base = "body main,body .brand{overflow-wrap:anywhere}"
            +"body .brand{min-width:0;white-space:normal;line-height:1.2}"
            +"body .brand-mark{flex:none}body .site-header{height:auto;min-height:80px;padding-block:12px}"
            +"body .hero>*{min-width:0}body a:focus-visible,body summary:focus-visible{outline:3px solid currentColor;outline-offset:4px}"
            +"@media(max-width:980px){body .desktop-nav,body .header-cta{display:none}body .mobile-menu{display:block;margin-left:auto;flex:none}}";
        String layout;
        if ("luxury-minimal".equals(style)) {
            base += "body{--accent:#805326;--muted:#665d53}body .button-primary,body .brand-mark{color:white}"
                +"body .button,body .header-cta{border-radius:3px}";
            layout = "body .hero{grid-template-columns:1fr;text-align:center;gap:36px}"
                +"body .hero-desc{margin-left:auto;margin-right:auto}body .hero-actions,body .eyebrow{justify-content:center}"
                +"body .hero-media{height:clamp(320px,40vw,530px);box-shadow:none}";
        } else if ("modern-bistro".equals(style)) {
            layout = "body .hero{grid-template-columns:1fr 1fr;gap:5%}"
                +"body .hero-media{grid-column:1;grid-row:1;border-radius:48% 48% 16px 16px}"
                +"body .hero-copy{grid-column:2;grid-row:1}";
        } else if ("studio-bold".equals(style)) {
            base += "body .hero h1,body .inner-page h1{font-weight:800;letter-spacing:-.06em}"
                +"body .button,body .hero-media{border-radius:4px}";
            layout = "body .hero{grid-template-columns:1.2fr 1fr;gap:4%}"
                +"body .hero-media{box-shadow:12px 12px 0 var(--accent-2)}";
        } else if ("italian-editorial".equals(style)) {
            layout = "body .hero{grid-template-columns:1fr 1.1fr;gap:6%}"
                +"body .hero-media{border-radius:160px 12px 12px 12px;height:560px}"
                +"body .hero-copy{border-top:1px solid var(--accent)}";
        } else return "";
        return base+"@media(min-width:761px){"+layout+"}\n";
    }
}
