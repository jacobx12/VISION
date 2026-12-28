package sk.vision.assistant;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Asset planning and provenance layer for VISION websites.
 * It does not scrape or copy provider catalogs. Search adapters can be added
 * later; every chosen asset must carry source and attribution metadata.
 */
public final class WebsiteAssetEngine {
    private WebsiteAssetEngine() {}

    public static final class Request {
        public final String id, section, query, aspect, purpose;
        public Request(String id, String section, String query, String aspect, String purpose) {
            this.id=id; this.section=section; this.query=query;
            this.aspect=aspect; this.purpose=purpose;
        }
    }

    public static final class AssetReference {
        public final String id, url, provider, creator, sourcePage, license, alt;
        public AssetReference(String id, String url, String provider, String creator,
                              String sourcePage, String license, String alt) {
            this.id=clean(id,64); this.url=clean(url,2048);
            this.provider=clean(provider,40); this.creator=clean(creator,120);
            this.sourcePage=clean(sourcePage,2048); this.license=clean(license,120);
            this.alt=clean(alt,240);
        }
    }

    public static List<Request> defaultRequests(String businessName, String type) {
        String name = clean(businessName, 80);
        List<Request> out = new ArrayList<>();
        if (StudioBrief.pizza(type)) {
            String[] slots={"hero","food-01","food-02","interior","gallery-01","gallery-02"};
            String[] subjects={"margherita pizza basil","margherita pizza close up","diavola salami pizza","wood fired pizza oven","mushroom bianca pizza","pizza crust detail"};
            for(int i=0;i<slots.length;i++)out.add(new Request(slots[i],i==0?"hero":i<3?"menu":"gallery",subjects[i]+" "+name,"1:1","Pizza • ilustračný obrázok AI"));
        } else if (StudioComponents.food(type)) {
            out.add(new Request("hero", "hero", "premium editorial food photography "
                    + name + " restaurant interior or signature dish", "16:9", "Hero image"));
            out.add(new Request("food-01", "menu", "authentic freshly made signature dish "
                    + name, "4:3", "Menu item image"));
            out.add(new Request("food-02", "menu", "artisan food close up ingredients "
                    + name, "4:3", "Menu item image"));
            out.add(new Request("interior", "story", "warm premium restaurant interior "
                    + name, "4:3", "Atmosphere image"));
            out.add(new Request("gallery-01", "gallery", "restaurant kitchen chef craftsmanship "
                    + name, "1:1", "Gallery image"));
            out.add(new Request("gallery-02", "gallery", "restaurant food table setting "
                    + name, "1:1", "Gallery image"));
        } else {
            out.add(new Request("hero", "hero", "premium brand editorial photography "
                    + name, "16:9", "Hero image"));
            // Retain the original file IDs used by existing VISION pages.
            out.add(new Request("food-01", "menu", "editorial service or product "
                    + name, "4:3", "Offer image"));
            out.add(new Request("food-02", "menu", "product or craftsmanship detail "
                    + name, "4:3", "Offer detail"));
            out.add(new Request("interior", "story", "professional brand workspace "
                    + name, "4:3", "Story image"));
            out.add(new Request("gallery-01", "gallery", "brand portfolio photography "
                    + name, "1:1", "Gallery image"));
            out.add(new Request("gallery-02", "gallery", "professional service detail "
                    + name, "1:1", "Gallery image"));
        }
        return Collections.unmodifiableList(out);
    }

    /** Only approved image-CDN origins are accepted for remote preview assets. */
    public static boolean isAllowedImageUrl(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl == null ? "" : rawUrl.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null) return false;
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return "images.unsplash.com".equals(host)
                    || "images.pexels.com".equals(host)
                    || host.endsWith(".vision-assets.local");
        } catch (Exception ignored) { return false; }
    }

    public static boolean isPublishable(AssetReference asset) {
        if (asset == null || !isAllowedImageUrl(asset.url)) return false;
        if (asset.provider.isEmpty() || asset.creator.isEmpty()
                || asset.sourcePage.isEmpty() || asset.license.isEmpty()) return false;
        try {
            URI source = URI.create(asset.sourcePage);
            return "https".equalsIgnoreCase(source.getScheme()) && source.getHost() != null;
        } catch (Exception ignored) { return false; }
    }

    public static String manifestJson(String businessName, String type,
                                      List<AssetReference> selected) {
        return manifest(businessName,type,selected,Collections.<String,StudioPhotos.Photo>emptyMap());
    }
    static String manifest(String businessName,String type,List<AssetReference> selected,
                           java.util.Map<String,StudioPhotos.Photo> photos) {
        StringBuilder json = new StringBuilder();
        json.append("{\"schema\":1,\"business\":\"")
                .append(jsonEscape(businessName)).append("\",\"type\":\"")
                .append(jsonEscape(type)).append("\",\"assets\":[");
        List<Request> requests = defaultRequests(businessName, type);
        for (int i=0;i<requests.size();i++) {
            if (i>0) json.append(',');
            Request r=requests.get(i);
            AssetReference asset=find(selected,r.id);
            if (asset==null && "interior".equals(r.id) && !StudioComponents.food(type)) asset=find(selected,"story");
            json.append("{\"id\":\"").append(jsonEscape(r.id))
                    .append("\",\"section\":\"").append(jsonEscape(r.section))
                    .append("\",\"query\":\"").append(jsonEscape(r.query))
                    .append("\",\"aspect\":\"").append(jsonEscape(r.aspect))
                    .append("\",\"purpose\":\"").append(jsonEscape(r.purpose)).append("\"");
            StudioPhotos.Photo photo=photos.get(r.id);
            if(photo!=null){
                json.append(",\"status\":\"local_photo\",\"rights_verified\":false,\"file\":\"assets/").append(r.id)
                    .append(".jpg\",\"creator\":\"").append(jsonEscape(photo.creator))
                    .append("\",\"source\":\"").append(jsonEscape(photo.source))
                    .append("\",\"license\":\"").append(jsonEscape(photo.license))
                    .append("\",\"alt\":\"").append(jsonEscape(photo.alt)).append('"');
            } else if (asset != null && isPublishable(asset)) {
                json.append(",\"url\":\"").append(jsonEscape(asset.url))
                        .append("\",\"provider\":\"").append(jsonEscape(asset.provider))
                        .append("\",\"creator\":\"").append(jsonEscape(asset.creator))
                        .append("\",\"source_page\":\"").append(jsonEscape(asset.sourcePage))
                        .append("\",\"license\":\"").append(jsonEscape(asset.license))
                        .append("\",\"alt\":\"").append(jsonEscape(asset.alt)).append('\"');
            } else {
                json.append(",\"status\":\"needs_asset\"");
            }
            json.append('}');
        }
        return json.append("]}").toString();
    }

    private static AssetReference find(List<AssetReference> assets, String id) {
        if (assets == null) return null;
        for (AssetReference asset : assets) if (asset != null && id.equals(asset.id)) return asset;
        return null;
    }
    private static String jsonEscape(String value) {
        if (value == null) return "";
        return value.replaceAll("[\\p{Cntrl}&&[^\\r\\n]]"," ").replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n");
    }
    private static String clean(String value, int max) {
        if (value == null) return "";
        String safe=value.replace('\u0000',' ').replaceAll("[\\r\\n\\t]+"," ").trim();
        return safe.length()>max?safe.substring(0,max):safe;
    }
}
