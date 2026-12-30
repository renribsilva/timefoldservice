package com.acme.schooltimetabling.domain;

public record StudyPlacement(
        TimeGrain startTimeGrain,
        int durationInMinutes) {
}
