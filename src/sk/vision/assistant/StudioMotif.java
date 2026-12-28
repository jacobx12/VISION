package sk.vision.assistant;

/** Geometric artwork for drafts. No third-party photos or remote calls. */
final class StudioMotif {
    private StudioMotif() {}
    static String render(String slot,String label,WebsiteDesignSystem.Theme t) {
        String bg=t.surface,ink=t.accent,paper=t.text,mid=t.accent2;
        StringBuilder s=new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 1200 800' role='img'>");
        s.append("<title>").append(WebsiteProjectEngine.escape(label)).append(" · ilustrácia</title>");
        if("luxury-minimal".equals(t.id)){
            bg="#e5d7bf";ink="#88432e";mid="#b86a43";paper="#fff5df";
        }
        s.append("<rect width='1200' height='800' fill='").append(bg).append("'/>");
        s.append("<g>");
        if("food-01".equals(slot)) {
            s.append("<circle cx='600' cy='400' r='326' fill='").append(ink).append("'/>");
            for(int i=0;i<8;i++) {
                s.append("<path d='M600 395 Q390 185 600 95 Q810 185 600 395' fill='")
                    .append(i%2==0?paper:bg).append("' transform='rotate(").append(45*i).append(" 600 400)'/>");
            }
            s.append("<circle cx='600' cy='400' r='54' fill='").append(mid).append("'/>");
        } else if("food-02".equals(slot)) {
            s.append("<rect width='1200' height='800' fill='").append(mid).append("'/>");
            for(int i=0;i<14;i++) s.append("<circle cx='").append(330+i*40)
                .append("' cy='").append(460-i*9).append("' r='245' stroke='").append(bg)
                .append("' stroke-width='9' fill='none'/>");
            s.append("<circle cx='689' cy='251' r='120' fill='").append(ink).append("'/>");
        } else if("interior".equals(slot)) {
            for(int i=0;i<7;i++) {
                s.append("<path d='M300 850V360a300 300 0 0 1 600 0V850Z' transform='translate(")
                    .append((i-3)*125).append(" ").append(i*47).append(")' fill='")
                    .append(i%2==0?ink:bg).append("'/>");
            }
            s.append("<circle cx='500' cy='190' r='63' fill='").append(paper).append("'/>");
        } else if("gallery-01".equals(slot)) {
            for (int i=0;i<32;i++) s.append("<path d='M600 400L450 -320H580Z' fill='")
                .append(i%2==0?mid:ink).append("' transform='rotate(").append(i*11.25).append(" 600 400)'/>");
            s.append("<circle cx='600' cy='400' r='120' fill='").append(bg).append("'/>");
        } else if("gallery-02".equals(slot)) {
            for (int i=0;i<10;i++) s.append("<rect x='").append(90+i*100)
                .append("' y='").append(70+Math.abs(i-4)*62)
                .append("' width='90' height='800' rx='45' fill='")
                .append(i%2==0?mid:ink).append("'/>");
        } else if("studio-bold".equals(t.id)){
            for(int i=0;i<18;i++) {
                s.append("<rect x='").append(245+i*24).append("' y='").append(180+i*5)
                    .append("' width='300' height='360' rx='70' fill='").append(bg)
                    .append("' stroke='").append(i<10?ink:mid).append("' stroke-width='9' transform='rotate(")
                    .append(i*6-44).append(" 600 400)'/>");
            }
        } else if("luxury-minimal".equals(t.id)){
            s.append("<circle cx='690' cy='270' r='127' fill='").append(paper).append("'/>")
                .append("<path d='M-200 660 Q450 65 1400 580 V820 H-200Z' fill='").append(mid).append("'/>")
                .append("<path d='M-200 810 Q535 385 1400 305 V820 H-200Z' fill='").append(ink).append("'/>");
            for(int i=0;i<16;i++) s.append("<path d='M-200 860 Q600 ").append(360+i*32)
                .append(" 1400 ").append(329+i*55).append("' fill='none' stroke='").append(bg).append("' stroke-width='2'/>");
            s.append("<g fill='#462c24'><path d='M475 366v-60l78-42 70 42v72z'/>")
                .append("<ellipse cx='437' cy='286' rx='15' ry='94'/><ellipse cx='397' cy='315' rx='16' ry='78'/></g>")
                .append("<path d='M553 264l78 42v69h-78z' fill='").append(paper).append("'/>");
        } else if("modern-bistro".equals(t.id)){
            s.append("<circle cx='600' cy='395' r='290' fill='").append(mid).append("'/>")
                .append("<circle cx='600' cy='395' r='260' fill='").append(bg).append("'/>");
            for(int i=0;i<12;i++) s.append("<ellipse cx='600' cy='265' rx='45' ry='98' fill='")
                .append(i%2==0?mid:ink).append("' transform='rotate(").append(i*30).append(" 600 395)'/>");
            s.append("<circle cx='600' cy='395' r='46' fill='").append(paper).append("'/>");
        } else {
            s.append("<path d='M310 810V352a290 290 0 0 1 580 0V810Z' fill='#a4422d'/>")
                .append("<circle cx='600' cy='347' r='202' fill='").append(ink).append("'/>");
            for(int i=0;i<12;i++) s.append("<path d='M120 460 Q440 345 610 485 T1120 460' fill='none' stroke='")
                .append(i%3==0?paper:bg).append("' stroke-width='11' transform='translate(0 ").append(i*24).append(")'/>");
        }
        return s.append("</g></svg>").toString();
    }
}
