package com.pyjavabridge.client.capabilities;

import java.util.Map;

@FunctionalInterface
public interface CapabilityMethod {
    Object invoke(CommandContext context, Map<String, Object> args) throws Exception;
}
