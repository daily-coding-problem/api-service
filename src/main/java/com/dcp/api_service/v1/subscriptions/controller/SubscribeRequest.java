package com.dcp.api_service.v1.subscriptions.controller;

// Everything a visitor may choose about their own sign-up; other fields in the body are ignored
public record SubscribeRequest(String email, String timezone) {
}
