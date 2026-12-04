/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.control;

/**
 * JSON response envelope returned by the IceBridge control API.
 *
 * @param <T> payload type
 */
public final class ApiResponse<T> {

  /** True when the request succeeded; the HTTP status is 200 for true and 400 otherwise. */
  public boolean ok;

  /** Short error message when {@link #ok} is false, null on success. */
  public String error;

  /** Endpoint-specific result, present only on success. */
  public T data;

  /** Creates an empty response for JSON deserialization (all fields default). */
  public ApiResponse() {}

  private ApiResponse(boolean ok, T data, String error) {
    this.ok = ok;
    this.data = data;
    this.error = error;
  }

  /**
   * Builds a successful response.
   *
   * @param data the result to return, may be null
   */
  public static <T> ApiResponse<T> success(T data) {
    return new ApiResponse<>(true, data, null);
  }

  /**
   * Builds a failed response with no data.
   *
   * @param error short message safe to show a client
   */
  public static <T> ApiResponse<T> error(String error) {
    return new ApiResponse<>(false, null, error);
  }
}
