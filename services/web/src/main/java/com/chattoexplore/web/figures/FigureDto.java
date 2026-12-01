package com.chattoexplore.web.figures;

/** Detail pane (FigureDetail §5) = every card field plus the detail fields. */
public record FigureDto(long id, String kind, String name, String title, String imageThumbUrl, Integer birthYear,
        Integer deathYear, String yearPrecision, Integer reignStart, Integer reignEnd, String reignText,
        Integer anchorYear, String shortInfo, boolean legendary, String birthName, String otherNames, String dynasty,
        String period, String category, String hometown, String detailMd, String imageUrl, String imageAuthor,
        String imageLicense, String imageSourceUrl, String wikiUrl, String wikidataId, Integer birthYearEstimated) {
}
