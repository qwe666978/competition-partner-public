import { createRouter, createWebHistory } from 'vue-router'
import { esportsEnabled, isEsportsPath } from '../features/release/features'

export const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(to, _from, savedPosition) {
    if (savedPosition) return savedPosition
    if (
      to.path === '/account' &&
      to.hash === '#profile-form' &&
      document.getElementById('profile-form')
    ) {
      return { el: '#profile-form', top: 16 }
    }
    return { top: 0 }
  },
  routes: [
    {
      path: '/account/reminders',
      component: () => import('../features/notification/RemindersPage.vue'),
    },
    { path: '/account/reports', component: () => import('../features/governance/ReportsPage.vue') },
    {
      path: '/admin/reports',
      component: () => import('../features/governance/ReportQueuePage.vue'),
    },
    { path: '/admin/overview', component: () => import('../features/governance/OverviewPage.vue') },
    {
      path: '/account/review-followups/:id',
      component: () => import('../features/review/ReviewFollowupPage.vue'),
    },
    {
      path: '/admin/review-rechecks',
      component: () => import('../features/review/ReviewRechecksPage.vue'),
    },
    {
      path: '/forgot-password',
      component: () => import('../features/auth/ForgotPasswordPage.vue'),
    },
    {
      path: '/account/security/recovery',
      component: () => import('../features/user/security/RecoverySettingsPage.vue'),
    },
    {
      path: '/admin/account-requests',
      component: () => import('../features/user/security/AdminAccountsPage.vue'),
    },
    {
      path: '/account/game-profile',
      component: () => import('../features/matching/esports/GameProfilePage.vue'),
    },
    {
      path: '/admin/matching-games/:game/options',
      component: () => import('../features/matching/esports/GameCatalogPage.vue'),
    },
    {
      path: '/account/teams/:id/game-jobs',
      component: () => import('../features/matching/esports/GameJobsPage.vue'),
    },
    {
      path: '/account/matching-setup',
      component: () => import('../features/matching/setup/MatchingSetupPage.vue'),
    },
    {
      path: '/account/recommendations',
      component: () => import('../features/matching/recommendations/RecommendationsPage.vue'),
    },
    {
      path: '/account/recommendation-sharing',
      component: () => import('../features/matching/recommendations/RecommendationSharingPage.vue'),
    },
    {
      path: '/account/teams/:id/recommendations',
      component: () =>
        import('../features/matching/recommendations/RecommendationPositionsPage.vue'),
    },
    {
      path: '/account/teams/:id/recommendations/:code',
      component: () => import('../features/matching/recommendations/RecommendationsPage.vue'),
    },
    {
      path: '/account/game-region-matching',
      component: () => import('../features/user/game-region-consent/GameRegionConsentPage.vue'),
    },
    {
      path: '/account/game-regions',
      component: () => import('../features/user/game-regions/GameRegionsPage.vue'),
    },
    {
      path: '/account/game-platform-matching',
      component: () => import('../features/user/game-platform-consent/GamePlatformConsentPage.vue'),
    },
    {
      path: '/account/game-matching',
      component: () => import('../features/user/game-consent/GameConsentPage.vue'),
    },
    {
      path: '/account/sport-venue-matching',
      component: () => import('../features/user/sport-venue-consent/SportVenueConsentPage.vue'),
    },
    {
      path: '/account/teams/:id/sport-venues',
      component: () => import('../features/team/sport-venues/TeamVenuePage.vue'),
    },
    {
      path: '/account/sport-venues',
      component: () => import('../features/user/sport-venues/SportVenuesPage.vue'),
    },
    {
      path: '/admin/matching-sport-venues',
      component: () => import('../features/matching/sport-venue-catalog/AdminSportVenuesPage.vue'),
    },
    {
      path: '/account/sport-time-matching',
      component: () => import('../features/user/sport-time-consent/SportTimeConsentPage.vue'),
    },
    {
      path: '/account/sport-levels',
      component: () => import('../features/user/sport-levels/SportLevelsPage.vue'),
    },
    {
      path: '/account/sport-level-matching',
      component: () => import('../features/user/sport-level-consent/SportLevelConsentPage.vue'),
    },
    {
      path: '/account/sport-position-matching',
      component: () =>
        import('../features/user/sport-position-consent/SportPositionConsentPage.vue'),
    },
    {
      path: '/account/teams/:id/position-sport-level',
      component: () => import('../features/team/position-sport-level/PositionSportLevelIndex.vue'),
    },
    {
      path: '/account/teams/:id/position-sport-level/:code',
      component: () => import('../features/team/position-sport-level/PositionSportLevelPage.vue'),
    },
    {
      path: '/account/teams/:id/position-sport',
      component: () => import('../features/team/position-sport/PositionSportIndex.vue'),
    },
    {
      path: '/account/teams/:id/position-sport/:code',
      component: () => import('../features/team/position-sport/PositionSportPage.vue'),
    },
    {
      path: '/account/sport-positions',
      component: () => import('../features/user/sport-positions/SportPositionsPage.vue'),
    },
    {
      path: '/admin/matching-games',
      component: () => import('../features/matching/game-catalog/AdminGameCatalogPage.vue'),
    },
    {
      path: '/admin/matching-sports',
      component: () => import('../features/matching/sport-catalog/AdminSportCatalogPage.vue'),
    },
    {
      path: '/account/teams/:id/game-region',
      component: () => import('../features/team/game-region/TeamRegionPage.vue'),
    },
    {
      path: '/account/teams/:id/game-platform',
      component: () => import('../features/team/game-platform/TeamPlatformPage.vue'),
    },
    {
      path: '/account/teams/:id/game',
      component: () => import('../features/team/game/TeamGamePage.vue'),
    },
    {
      path: '/account/teams/:id/sport',
      component: () => import('../features/team/sport/TeamSportPage.vue'),
    },
    {
      path: '/account/game-platforms',
      component: () => import('../features/user/game-platforms/GamePlatformsPage.vue'),
    },
    {
      path: '/account/personal-game',
      name: 'personal-game',
      component: () => import('../features/user/personal-game/PersonalGamePage.vue'),
    },
    {
      path: '/account/personal-sport',
      name: 'personal-sport',
      component: () => import('../features/user/personal-sport/PersonalSportPage.vue'),
    },
    {
      path: '/account/matching-candidates',
      component: () => import('../features/team/matching-candidates/MatchingCandidatesPage.vue'),
    },
    {
      path: '/account/experience-matching-settings',
      component: () => import('../features/user/experience-matching/ExperienceMatchingPage.vue'),
    },
    {
      path: '/admin/review-appeal-tasks/:id/decision',
      component: () => import('../features/review/ReviewAppealDecisionPage.vue'),
    },
    {
      path: '/account/teams/:id/received-reviews/:target/appeal/decision',
      component: () => import('../features/review/ReviewAppealResultPage.vue'),
    },
    {
      path: '/account/teams/:id/reviews/:target/appeal-decision',
      component: () => import('../features/review/ReviewAppealResultPage.vue'),
      props: { asAuthor: true },
    },
    {
      path: '/account/teams/:id/received-reviews/:target/appeal/review-authorization',
      component: () => import('../features/review/ReviewAppealAuthorizationPage.vue'),
    },
    {
      path: '/admin/review-appeal-tasks',
      component: () => import('../features/review/ReviewAppealTaskQueuePage.vue'),
    },
    {
      path: '/admin/review-appeal-tasks/:id',
      component: () => import('../features/review/ReviewAppealTaskDetailPage.vue'),
    },
    {
      path: '/account/teams/:id/received-reviews/:target/appeal',
      component: () => import('../features/review/ReviewAppealPage.vue'),
    },
    {
      path: '/account/teams/:id/reviews/:target/score-sharing',
      component: () => import('../features/review/ReviewSharingPage.vue'),
    },
    {
      path: '/account/teams/:id/received-reviews/:target',
      component: () => import('../features/review/ReceivedReviewPage.vue'),
    },
    {
      path: '/account/teams/:id/reviews/:target',
      component: () => import('../features/review/PrivateReviewPage.vue'),
    },
    {
      path: '/account/teams/:id/reviews/:target/eligibility',
      component: () => import('../features/review/ReviewEligibilityPage.vue'),
    },
    {
      path: '/account/reviews',
      component: () => import('../features/review/ReviewCenterPage.vue'),
    },
    {
      path: '/account/teams/:id/cooperation-partners',
      component: () => import('../features/review/CooperationPartnersPage.vue'),
    },
    {
      path: '/account/teams/:id/cooperation-windows/:target',
      component: () => import('../features/review/CooperationWindowPage.vue'),
    },
    {
      path: '/account/experiences/:id/award-verification-publication',
      component: () => import('../features/resume/AwardVerificationPage.vue'),
    },
    {
      path: '/account/experiences/:id/verification-publication',
      component: () => import('../features/resume/ResumeVerificationPage.vue'),
    },
    {
      path: '/account/experiences/:id/source-publication',
      component: () => import('../features/resume/ResumeSourcePage.vue'),
    },
    {
      path: '/account/resume-publication',
      component: () => import('../features/resume/ResumePublicProfilePage.vue'),
    },
    {
      path: '/account/experiences/:id/publish',
      component: () => import('../features/resume/ExperiencePublishPage.vue'),
    },
    {
      path: '/resumes/:publicId',
      component: () => import('../features/resume/PublicResumePage.vue'),
    },
    {
      path: '/account/experiences/:id/publication',
      component: () => import('../features/resume/ExperiencePublicationPage.vue'),
    },
    {
      path: '/account/experiences/:id/revisions/:version/evidence-reviews',
      component: () => import('../features/resume/OwnEvidenceReviewsPage.vue'),
    },
    {
      path: '/account/experiences/:id/revisions/:version/evidence-reviews/:request',
      component: () => import('../features/resume/OwnEvidenceReviewDetailPage.vue'),
    },
    {
      path: '/admin/evidence-review-tasks',
      component: () => import('../features/resume/EvidenceTaskQueuePage.vue'),
    },
    {
      path: '/admin/evidence-review-tasks/:request',
      component: () => import('../features/resume/EvidenceTaskDetailPage.vue'),
    },
    {
      path: '/account/experiences/:id/revisions/:version/evidence',
      component: () => import('../features/resume/ExperienceEvidencePage.vue'),
    },
    {
      path: '/account/experiences/:id/awards/:awardId/remove',
      component: () => import('../features/resume/ExperienceAwardRemovePage.vue'),
    },
    {
      path: '/account/experiences/:id/awards/:awardId/edit',
      component: () => import('../features/resume/ExperienceAwardEditPage.vue'),
    },
    {
      path: '/account/experiences/:id/awards',
      component: () => import('../features/resume/ExperienceAwardsPage.vue'),
    },
    {
      path: '/account/experiences/:id/history/:version/awards',
      component: () => import('../features/resume/ExperienceAwardsPage.vue'),
    },
    {
      path: '/account/experiences/:id/event-link',
      component: () => import('../features/resume/ExperienceEventLinkPage.vue'),
    },
    {
      path: '/account/experiences/:id/history/:version/event-link',
      component: () => import('../features/resume/ExperienceEventLinkPage.vue'),
    },
    {
      path: '/account/experiences/:id/team-link',
      component: () => import('../features/resume/ExperienceTeamLinkPage.vue'),
    },
    {
      path: '/account/experiences/:id/history/:version/team-link',
      component: () => import('../features/resume/ExperienceTeamLinkPage.vue'),
    },
    {
      path: '/account/experiences/:id/edit',
      component: () => import('../features/resume/ExperienceEditPage.vue'),
    },
    {
      path: '/account/experiences/:id/history',
      component: () => import('../features/resume/ExperienceHistoryPage.vue'),
    },
    {
      path: '/account/experiences',
      component: () => import('../features/resume/ExperienceListPage.vue'),
    },
    {
      path: '/account/experiences/new',
      component: () => import('../features/resume/ExperienceCreatePage.vue'),
    },
    {
      path: '/account/experiences/:id',
      component: () => import('../features/resume/ExperienceDetailPage.vue'),
    },
    {
      path: '/account/teams/:id/position-experience',
      component: () => import('../features/team/position-experience/PositionExperiencePage.vue'),
    },
    {
      path: '/account/personal-location',
      name: 'personal-location',
      component: () => import('../features/user/personal-location/PersonalLocationPage.vue'),
    },
    {
      path: '/account/teams/:id/position-location',
      component: () => import('../features/team/position-location/PositionLocationPage.vue'),
    },
    {
      path: '/account/personal-cooperation',
      name: 'personal-cooperation',
      component: () => import('../features/user/personal-cooperation/PersonalCooperationPage.vue'),
    },
    {
      path: '/account/teams/:id/position-cooperation',
      component: () => import('../features/team/position-cooperation/PositionCooperationPage.vue'),
    },
    {
      path: '/teams/:id/positions/:code/preview',
      component: () => import('../features/team/matching-preview/MatchingPreviewPage.vue'),
    },
    {
      path: '/account/teams/:id/position-time',
      component: () => import('../features/team/position-time/PositionTimePage.vue'),
    },
    {
      path: '/account/teams/:id/schedule',
      component: () => import('../features/team/schedule/TeamSchedulePage.vue'),
    },
    {
      path: '/account/teams/:id/matching',
      component: () => import('../features/team/matching-tags/TeamMatchingTagsPage.vue'),
    },
    {
      path: '/account/invitation-settings',
      component: () => import('../features/team/invitations/InvitationSettingsPage.vue'),
    },
    {
      path: '/account/team-invitations',
      component: () => import('../features/team/invitations/InvitationListPage.vue'),
    },
    {
      path: '/account/team-invitations/:id',
      component: () => import('../features/team/invitations/InvitationDetailPage.vue'),
    },
    {
      path: '/account/teams/:id/invitations/new',
      component: () => import('../features/team/invitations/InvitationCreatePage.vue'),
    },
    {
      path: '/account/captain-transfers',
      component: () => import('../features/team/transfers/TransferListPage.vue'),
    },
    {
      path: '/account/captain-transfers/:id',
      component: () => import('../features/team/transfers/TransferDetailPage.vue'),
    },
    {
      path: '/account/teams/:id/captain-transfer',
      component: () => import('../features/team/transfers/TransferCreatePage.vue'),
    },
    {
      path: '/account/team-memberships',
      component: () => import('../features/team/memberships/MembershipListPage.vue'),
    },
    {
      path: '/account/team-memberships/:id',
      component: () => import('../features/team/memberships/MembershipDetailPage.vue'),
    },
    {
      path: '/account/teams/:id/members',
      component: () => import('../features/team/memberships/MemberRosterPage.vue'),
    },
    {
      path: '/account/teams/:id/applications',
      component: () => import('../features/team/applications/CaptainApplicationListPage.vue'),
    },
    {
      path: '/account/teams/:id/applications/:request',
      component: () => import('../features/team/applications/CaptainApplicationDetailPage.vue'),
    },
    {
      path: '/teams/:id/apply',
      component: () => import('../features/team/applications/ApplicationCreatePage.vue'),
    },
    {
      path: '/account/team-applications',
      component: () => import('../features/team/applications/ApplicationListPage.vue'),
    },
    {
      path: '/account/team-applications/:id',
      component: () => import('../features/team/applications/ApplicationDetailPage.vue'),
    },
    {
      path: '/competitions/:id/teams',
      component: () => import('../features/team/public/PublicRecruitmentListPage.vue'),
    },
    {
      path: '/teams',
      name: 'public-team-discovery',
      component: () => import('../features/team/public/PublicRecruitmentListPage.vue'),
    },
    {
      path: '/teams/:id',
      component: () => import('../features/team/public/PublicRecruitmentDetailPage.vue'),
    },
    {
      path: '/admin/team-recruitment-submissions',
      component: () => import('../features/team/review/RecruitmentReviewQueuePage.vue'),
    },
    {
      path: '/admin/team-recruitment-submissions/:id',
      component: () => import('../features/team/review/RecruitmentReviewDetailPage.vue'),
    },
    {
      path: '/account/teams/:id/submissions',
      component: () => import('../features/team/submissions/SubmissionListPage.vue'),
    },
    {
      path: '/account/teams/:id/submissions/:submissionId',
      component: () => import('../features/team/submissions/SubmissionDetailPage.vue'),
    },
    {
      path: '/account/teams/:id/publish',
      component: () => import('../features/team/publish/PublicationPage.vue'),
    },
    {
      path: '/account/teams/:id/recruitment',
      component: () => import('../features/team/recruitment/RecruitmentEditorPage.vue'),
    },
    { path: '/account/teams', component: () => import('../features/team/TeamListPage.vue') },
    {
      path: '/account/teams/:id/source-migration',
      component: () => import('../features/team/migration/SourceMigrationPage.vue'),
    },
    {
      path: '/account/teams/:id/recruitment/revise',
      component: () => import('../features/team/revision/ReviseRecruitmentPage.vue'),
    },
    {
      path: '/account/teams/:id/close-recruitment',
      component: () => import('../features/team/closure/CloseRecruitmentPage.vue'),
    },
    {
      path: '/account/teams/:id/complete',
      component: () => import('../features/team/completion/CompleteTeamPage.vue'),
    },
    { path: '/account/teams/:id', component: () => import('../features/team/TeamDetailPage.vue') },
    {
      path: '/competitions/:id/create-team',
      component: () => import('../features/team/TeamCreatePage.vue'),
    },
    {
      path: '/admin/archive-appeals',
      component: () => import('../features/competition/publication/AppealReviewQueuePage.vue'),
    },
    {
      path: '/admin/archive-appeals/:id',
      component: () => import('../features/competition/publication/AppealReviewDetailPage.vue'),
    },
    {
      path: '/admin/competition-publication',
      component: () => import('../features/competition/publication/PublicationListPage.vue'),
    },
    {
      path: '/admin/competition-publication/:id',
      component: () => import('../features/competition/publication/PublicationDetailPage.vue'),
    },
    {
      path: '/account/competition-leads',
      component: () => import('../features/competition/leads/LeadListPage.vue'),
    },
    {
      path: '/account/competition-leads/:id',
      component: () => import('../features/competition/leads/LeadDetailPage.vue'),
    },
    {
      path: '/admin/competition-leads',
      component: () => import('../features/competition/leads/LeadListPage.vue'),
      props: { review: true },
    },
    {
      path: '/admin/competition-leads/:id',
      component: () => import('../features/competition/leads/LeadDetailPage.vue'),
      props: { review: true },
    },
    { path: '/', name: 'home', component: () => import('../features/home/HomePage.vue') },
    {
      path: '/competitions',
      name: 'competitions',
      component: () => import('../features/competition/moderation/PublicCompetitionListPage.vue'),
    },
    {
      path: '/competitions/:id',
      name: 'competition-public-detail',
      component: () => import('../features/competition/moderation/PublicCompetitionDetailPage.vue'),
    },
    {
      path: '/notifications',
      name: 'notifications',
      component: () => import('../features/competition/moderation/NotificationsPage.vue'),
    },
    {
      path: '/admin/competition-submissions',
      name: 'competition-review-queue',
      component: () => import('../features/competition/moderation/ReviewQueuePage.vue'),
    },
    {
      path: '/admin/competition-submissions/:revisionId',
      name: 'competition-review-detail',
      component: () => import('../features/competition/moderation/ReviewDetailPage.vue'),
    },
    { path: '/login', name: 'login', component: () => import('../features/auth/AuthPage.vue') },
    {
      path: '/register',
      name: 'register',
      component: () => import('../features/auth/AuthPage.vue'),
    },
    {
      path: '/account',
      name: 'account',
      component: () => import('../features/user/ProfilePage.vue'),
    },
    {
      path: '/account/matching-profile',
      name: 'matching-profile',
      component: () => import('../features/user/matching-profile/MatchingProfilePage.vue'),
    },
    {
      path: '/account/matching-consent',
      name: 'matching-consent',
      component: () => import('../features/user/matching-consent/MatchingConsentPage.vue'),
    },
    {
      path: '/account/discovery-settings',
      name: 'discovery-settings',
      component: () => import('../features/user/discovery-settings/DiscoverySettingsPage.vue'),
    },
    {
      path: '/account/security',
      name: 'security',
      component: () => import('../features/user/security/SecurityPage.vue'),
    },
    {
      path: '/account/competition-favorites',
      name: 'competition-favorites',
      component: () => import('../features/competition/discovery/FavoriteListPage.vue'),
    },
    {
      path: '/account/competition-drafts',
      name: 'competition-drafts',
      component: () => import('../features/competition/drafts/DraftListPage.vue'),
    },
    {
      path: '/account/competition-drafts/new',
      name: 'competition-draft-new',
      component: () => import('../features/competition/drafts/DraftEditorPage.vue'),
    },
    {
      path: '/account/competition-drafts/:id',
      name: 'competition-draft-edit',
      component: () => import('../features/competition/drafts/DraftEditorPage.vue'),
    },
    {
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('../features/home/NotFoundPage.vue'),
    },
  ],
})

router.beforeEach((to) => {
  if (!esportsEnabled.value && isEsportsPath(to.path))
    return { name: 'not-found', params: { pathMatch: ['module-unavailable'] } }
})
