package com.chattoexplore.web.figures;

/** Compact card (Timeline §5). {@code legendary} = year precision "legendary". */
public record CardDto(long id, String kind, String name, String title, String imageThumbUrl, Integer birthYear,
        Integer deathYear, String yearPrecision, Integer reignStart, Integer reignEnd, String reignText,
        Integer anchorYear, String shortInfo, boolean legendary) {
}
