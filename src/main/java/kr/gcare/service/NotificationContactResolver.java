package kr.gcare.service;

import java.util.Optional;

/** Resolves a member's contact at send time. The contact source is not specified, so none is stored or assumed. */
public interface NotificationContactResolver {
    /** False while no contact source is configured. */
    boolean isConfigured();
    /** Empty when the member has no usable contact for the channel. */
    Optional<String> resolve(String memberId,String channel);
}
