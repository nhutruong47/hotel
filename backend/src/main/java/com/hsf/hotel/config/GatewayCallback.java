package com.hsf.hotel.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an endpoint whose response body is dictated by a third party (for
 * example the VNPay IPN must answer {@code {"RspCode","Message"}} at the top
 * level, MoMo expects 204). Only such endpoints may bypass the
 * {@link ApiResponse} envelope; {@code ApiContractArchitectureTest} enforces it.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface GatewayCallback {
    /** Which external contract requires the raw response. */
    String value();
}
