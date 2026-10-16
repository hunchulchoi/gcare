import {registerPageModules} from './page-modules.js';
import {registerProfileVisibility} from './profile-visibility.js';
import {registerCalendarAudit} from './calendar-audit.js';
import {registerCalendarSlots} from './calendar-slots.js';
import { registerUiFeedback } from './ui-feedback.js';
import { registerConsents } from './consents.js';
import { registerAdminConsents } from './admin-consents.js';
import { registerAdminActivityReviews } from './admin-activity-reviews.js';
import { registerAdminVoucherClaims } from './admin-voucher-claims.js';
import { registerAdminNotificationDispatches } from './admin-notification-dispatches.js';
import { registerCaregiverSearch } from './caregiver-search.js';
import { registerFavoriteCaregivers } from './favorite-caregivers.js';
import { registerChildren } from './children.js';
import { registerCareDemands } from './care-demands.js';
import { registerDemandSnapshots } from './care-demand-snapshots.js';
import { registerMatchRequests, registerCaregiverMatchRequests } from './match-requests.js';
import { registerCaregiverProfile } from './caregiver-profile.js';
import { registerProfileHistory } from './profile-history.js';
import { registerCredentials } from './credentials.js';
import { registerInspectionHistory } from './inspection-history.js';
import { registerReviewCategories } from './review-categories.js';
import { registerNotificationTemplateEditor } from './notification-templates.js';
import { registerReviewDecisionEditor } from './review-decisions.js';
import { registerWorkNotes } from './work-notes.js';
import { registerActivityReports } from './activity-reports.js';
import { registerAdminMemberDirectory } from './admin-member-directory.js';
import { registerAdminStatistics } from './admin-statistics.js';
import { registerAdminMatchRequests } from './admin-match-requests.js';
import { registerAdminVoucherEligibleUsers } from './admin-voucher-eligible-users.js';
import { registerAdminReviewExpiries } from './admin-review-expiries.js';
import { registerVoucherAmountRules } from './voucher-amount-rules.js';
import { registerSatisfactionReviews } from './satisfaction-reviews.js';
import { registerVoucherAccount } from './voucher-account.js';
import { registerVoucherClaims } from './voucher-claims.js';
import { registerAdminVoucherAccounts } from './admin-voucher-accounts.js';
import { registerScrollMotion } from './scroll-motion.js';
import { registerMainMenu } from './main-menu.js';
import { registerAccordion } from './accordion.js';

window.addEventListener('pageshow', event => {
  // pagehide clears sensitive fields and disposes controllers; restore through fresh server authorization.
  if (event.persisted) window.location.reload();
});

document.addEventListener('DOMContentLoaded', () => {
  const dialog = window.Swal
    ? window.Swal.mixin({
        buttonsStyling: false,
        customClass: {
          confirmButton: 'krds-btn medium primary',
          cancelButton: 'krds-btn medium secondary',
        },
        confirmButtonText: '확인',
        cancelButtonText: '취소',
      })
    : { fire: () => Promise.reject(new Error('Confirmation service unavailable')) };
  window.Swal = dialog;
  const releaseFeedback=registerUiFeedback(document, dialog);
  window.addEventListener('pagehide', releaseFeedback, { once:true });
  registerPageModules(document, window, dialog, [
    ['[data-main-menu]',registerMainMenu],
    ['[data-accordion]',registerAccordion],
    ['[data-scroll-motion]',registerScrollMotion],
    ['[data-profile-visibility]',registerProfileVisibility],
    ['[data-calendar-manager]',registerCalendarSlots],
    ['[data-calendar-audit]',registerCalendarAudit],
    ['[data-consent-manager]',registerConsents],
    ['[data-admin-consents]',registerAdminConsents],
    ['[data-admin-activity-reviews]',registerAdminActivityReviews],
    ['[data-admin-voucher-claims]',registerAdminVoucherClaims],
    ['[data-admin-notification-dispatches]',registerAdminNotificationDispatches],
    ['[data-caregiver-search]',registerCaregiverSearch],
    ['[data-favorite-caregivers]',registerFavoriteCaregivers],
    ['[data-child-manager]',registerChildren],
    ['[data-demand-manager]',registerCareDemands],
    ['[data-demand-snapshots]',registerDemandSnapshots],
    ['[data-match-requests]',registerMatchRequests],
    ['[data-caregiver-match-requests]',registerCaregiverMatchRequests],
    ['[data-profile-manager]',registerCaregiverProfile],
    ['[data-profile-history]',registerProfileHistory],
    ['[data-credential-manager]',registerCredentials],
    ['[data-inspection-history]',registerInspectionHistory],
    ['[data-review-categories]',registerReviewCategories],
    ['[data-review-decision-editor]',registerReviewDecisionEditor],
    ['[data-notification-template-editor]',registerNotificationTemplateEditor],
    ['[data-work-notes]',registerWorkNotes],
    ['[data-activity-reports]',registerActivityReports],
    ['[data-admin-directory]',registerAdminMemberDirectory],
    ['[data-admin-statistics]',registerAdminStatistics],
    ['[data-admin-match-requests]',registerAdminMatchRequests],
    ['[data-admin-voucher-eligible]',registerAdminVoucherEligibleUsers],
    ['[data-admin-review-expiries]',registerAdminReviewExpiries],
    ['[data-voucher-amount-rules]',registerVoucherAmountRules],
    ['[data-satisfaction-reviews]',registerSatisfactionReviews],
    ['[data-voucher-account]',registerVoucherAccount],
    ['[data-voucher-claims]',registerVoucherClaims],
    ['[data-admin-voucher-accounts]',registerAdminVoucherAccounts],
  ]);
});
