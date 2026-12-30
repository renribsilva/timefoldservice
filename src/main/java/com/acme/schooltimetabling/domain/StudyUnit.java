package com.acme.schooltimetabling.domain;

import java.util.List;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.entity.PlanningPin;
import ai.timefold.solver.core.api.domain.variable.PlanningVariable;

@PlanningEntity
public class StudyUnit {

    @PlanningId
    private String id;

    private int durationInMinutes;

    private int priority;

    private List<String> prerequisiteIds;

    private boolean pinned;

    // Pode ficar sem horário quando a unidade não cabe na disponibilidade.
    @PlanningVariable(allowsUnassigned = true)
    private TimeGrain startTimeGrain;

    public StudyUnit() {
    }

    public StudyUnit(
            String id,
            int durationInMinutes,
            int priority,
            List<String> prerequisiteIds,
            boolean pinned,
            TimeGrain startTimeGrain) {
        this.id = id;
        this.durationInMinutes = durationInMinutes;
        this.priority = priority;
        this.prerequisiteIds = prerequisiteIds;
        this.pinned = pinned;
        this.startTimeGrain = startTimeGrain;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public int getDurationInMinutes() {
        return durationInMinutes;
    }

    public void setDurationInMinutes(int durationInMinutes) {
        this.durationInMinutes = durationInMinutes;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public List<String> getPrerequisiteIds() {
        return prerequisiteIds;
    }

    public void setPrerequisiteIds(List<String> prerequisiteIds) {
        this.prerequisiteIds = prerequisiteIds;
    }

    @PlanningPin
    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
    }

    public TimeGrain getStartTimeGrain() {
        return startTimeGrain;
    }

    public void setStartTimeGrain(TimeGrain startTimeGrain) {
        this.startTimeGrain = startTimeGrain;
    }
}
