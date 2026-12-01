package com.chattoexplore.web.figures;

/** Status code + JSON body produced by {@link FiguresApi}. */
public record ApiResponse(int status, String json) {
}
