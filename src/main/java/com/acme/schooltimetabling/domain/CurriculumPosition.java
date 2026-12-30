package com.acme.schooltimetabling.domain;

public record CurriculumPosition(
        String areaId,
        int areaOrder,
        String moduleId,
        int moduleOrder,
        String themeId,
        int themeOrder,
        String thematicUnitId,
        int thematicUnitOrder,
        String topicId,
        int topicOrder) {
}
