package com.fixhere.config;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

@TestConfiguration(proxyBeanMethods = false)
@Import({SecurityConfig.class, ApiExceptionHandler.class})
public class TestSecurityImports {}
