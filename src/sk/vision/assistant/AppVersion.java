package sk.vision.assistant;

/** VISION 8.13.0 — first proper public release of the public branch.
 *  EN: The public tree is fully name-free and neutral: every personal
 *  name was removed from strings, comments and defaults, the default
 *  user name is neutral (everyone sets their own in Settings), and
 *  the package is the neutral sk.vision.assistant. On top of 8.12.0
 *  (D7 structured agent plan, D6 unified fact memory, D10 core
 *  tests, D11 crash record) and 8.11.0 (ModelHealth router with
 *  circuit breaker, fallback behind a manual provider choice,
 *  20-message context).
 *  SK: Verejný strom je úplne bez osobného mena a neutrálny: meno
 *  bolo odstránené z textov, komentárov aj predvolených hodnôt,
 *  predvolené meno používateľa je neutrálne (každý si nastaví
 *  vlastné v Nastaveniach) a balík je neutrálny sk.vision.assistant.
 *  Nad verziou 8.12.0 a 8.11.0 bez ďalších funkčných zmien. */
public final class AppVersion {
    private AppVersion() {}
    public static final String NAME = "8.13.0";
    public static final int CODE = 102;
    public static final String PACKAGE = "sk.vision.assistant";
    public static final String BRAND = "VISION";
}
