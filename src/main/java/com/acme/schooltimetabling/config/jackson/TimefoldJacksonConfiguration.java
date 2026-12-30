package com.acme.schooltimetabling.config.jackson;

import jakarta.inject.Singleton;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;

import io.quarkus.jackson.ObjectMapperCustomizer;

@Singleton
public class TimefoldJacksonConfiguration implements ObjectMapperCustomizer {

    @Override
    public void customize(ObjectMapper objectMapper) {
        SimpleModule module = new SimpleModule("TimefoldConstraintWeightOverrides");

        module.addDeserializer(
                ConstraintWeightOverrides.class,
                new HardMediumSoftConstraintWeightOverridesDeserializer());

        objectMapper.registerModule(module);
    }
}
