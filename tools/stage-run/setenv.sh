#!/bin/sh
CATALINA_OPTS="$CATALINA_OPTS -Dorg.apache.tomcat.util.digester.PROPERTY_SOURCE=org.apache.tomcat.util.digester.EnvironmentPropertySource \
 -Duser.timezone=Asia/Seoul -Dspring.profiles.active=persistence \
 -Dgcare.jpa.dialect=kr.gcare.persistence.dialect.GcarePostgreSQLDialect \
 -Dgcare.session.cookie-secure=false \
 -Dgcare.crypto.active-key-id=${GCARE_CRYPTO_KEY_ID} -Dgcare.crypto.key.${GCARE_CRYPTO_KEY_ID}=${GCARE_CRYPTO_KEY} \
 -Dgcare.consent.address-item-code=address -Dgcare.consent.sensitive-item-code=sensitive \
 -Dgcare.consent.credential-item-code=credential -Dgcare.consent.voucher-account-item-code=voucher-account \
 -Dgcare.demand.required-fields=addressDetail,regionCode,careType -Dgcare.child.required-fields=gender,relation,birthYearMonth \
 -Dgcare.profile.required-fields=gender,birthYearMonth,qualifications -Dgcare.profile.submission-policy-version=stage-v1 \
 -Dgcare.profile.visibility-allowed-fields=qualifications,careTypes,regionCodes,selfIntroduction,desiredHourlyRate,availableAgeBands,gender \
 -Dgcare.profile.visibility-policy-version=stage-v1 \
 -Dgcare.review.approval-validity-mode=EXPLICIT_RANGE -Dgcare.review.decision-authority=ROLE_ADMIN \
 -Dgcare.review.decision-policy-version=stage-v1 -Dgcare.review.criteria-publication-policy-version=stage-v1 \
 -Dgcare.review.owner-results-policy-version=stage-v1 \
 -Dgcare.child.deletion-mode=ARCHIVE -Dgcare.demand.deletion-mode=ARCHIVE -Dgcare.profile.deletion-mode=CLEAR_WORKING -Dgcare.credential.deletion-mode=ARCHIVE \
 -Dgcare.credential.allowed-formats=PDF,PNG,JPEG -Dgcare.credential.document-types=QUALIFICATION,CAREER,CRIMINAL \
 -Dgcare.credential.max-bytes=10485760 -Dgcare.credential.image-max-pixels=16777216 -Dgcare.credential.storage-mode=JPA_BLOB \
 -Dgcare.credential.scanner.provider=CLAMAV -Dgcare.credential.scanner.transport=LOOPBACK_TCP -Dgcare.credential.scanner.host=127.0.0.1 \
 -Dgcare.credential.scanner.port=3310 -Dgcare.credential.scanner.timeout-ms=30000 -Dgcare.credential.scanner.policy-version=stage-clamav-v1 \
 -Dgcare.credential.scanner.pending-lease-ms=600000 \
 -Dgcare.notification.sender=demo \
 -Dgcare.demo.login-accounts=${GCARE_DEMO_LOGIN_ACCOUNTS}"
export CATALINA_OPTS
