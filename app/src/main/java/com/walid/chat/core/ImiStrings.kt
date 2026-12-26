package com.walid.chat.core

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

data class ImiCoreStrings(
    val language: AppLanguage,
    // Bottom Nav
    val navChats: String,
    val navStatus: String,
    val navReels: String,
    val navCalls: String,
    val navProfile: String,
    val navAcademy: String,
    // Common
    val appName: String,
    val offlineBanner: String,
    val close: String,
    val cancel: String,
    val confirm: String,
    val save: String,
    val edit: String,
    val add: String,
    val back: String,
    val share: String,
    val delete: String,
    val search: String,
    val todayLabel: String,
    val yesterdayLabel: String,
    val nextBtn: String,
    val retryBtn: String,
    val loadingLabel: String,
    val okBtn: String,
    val sendBtn: String,
    val refreshBtn: String,
    val clearBtn: String,
    val removeBtn: String,
    val continueBtn: String,
    val skipBtn: String,
    // Chats
    val allChats: String,
    val unreadChats: String,
    val groupsOnly: String,
    val startConversation: String,
    val newGroup: String,
    val friendsAndRequests: String,
    val noChatsTitle: String,
    val noChatsDesc: String,
    val startChatOrAddFriend: String,
    val typeMessage: String,
    val sendLocation: String,
    val recordVoice: String,
    val attachMedia: String,
    val onlineNow: String,
    val typingNow: String,
    val offlineNow: String,
    val membersCount: String,
    val audioCallTitle: String,
    val videoCallTitle: String,
    val openInMaps: String,
    val voiceMessageLabel: String,
    val videoAttachmentLabel: String,
    val attachmentUnavailableLabel: String,
    val chatsFilterEmpty: String,
    val chatsGroupBadge: String,
    val chatsDirectSubtitle: String,
    val chatsSearchTitle: String,
    val chatsSearchPlaceholder: String,
    val chatsSearchEmpty: String,
    val chatsSendFriendRequestBtn: String,
    val chatsRequestSentLabel: String,
    val chatsNewGroupTitle: String,
    val chatsGroupNameLabel: String,
    val chatsSelectFriendsLabel: String,
    val chatsCreateGroupBtn: String,
    val chatsFriendsModalTitle: String,
    val chatsReceivedRequests: String,
    val chatsSentRequests: String,
    val chatsMyFriends: String,
    val chatsAcceptBtn: String,
    val chatsRejectBtn: String,
    val chatsNoFriendsYet: String,
    val chatsNoPendingRequests: String,
    val chatRoomQueuedOffline: String,
    val chatRoomLocationPermission: String,
    val chatRoomLocationUnavailable: String,
    val chatRoomVoiceSoon: String,
    val chatRoomReplyLabel: String,
    val chatRoomCancelReply: String,
    val chatRoomDeleteForMe: String,
    val chatRoomDeleteMsgConfirm: String,
    val chatRoomReportUser: String,
    val chatRoomBlockUser: String,
    val chatRoomGroupInfoTitle: String,
    // Status
    val statusTitle: String,
    val statusSubtitle: String,
    val newStatusPrompt: String,
    val publishStatusBtn: String,
    val myActiveStatuses: String,
    val friendsStatuses: String,
    val noOwnStatuses: String,
    val noFriendsStatuses: String,
    val statusHoursSuffix: String,
    val statusMyLabel: String,
    val statusAddBadgeDesc: String,
    val statusWriteFirstError: String,
    val statusAddedSuccess: String,
    val statusDeletedSuccess: String,
    // Reels
    val reelsForYou: String,
    val postReelBtn: String,
    val noReelsTitle: String,
    val noReelsDesc: String,
    val originalAudioLabel: String,
    val commentsLabel: String,
    val likeLabel: String,
    val soundLabel: String,
    val muteLabel: String,
    val approvedLabel: String,
    val pendingLabel: String,
    val reelsCreatePageTitle: String,
    val reelsEditPageTitle: String,
    val reelsHandleLabel: String,
    val reelsHandleHint: String,
    val reelsHandleMinLengthError: String,
    val reelsCreatorBioLabel: String,
    val reelsCreatePageSubmit: String,
    val reelsEditPageSubmit: String,
    val reelsUploadTitle: String,
    val reelsPublishingAsPrefix: String,
    val reelsCaptionLabel: String,
    val reelsCaptionHint: String,
    val reelsEditMyPageBtn: String,
    val reelsMyPageBtn: String,
    val reelsMyPageTitle: String,
    val reelsMyReelsCountLabel: String,
    val reelsTotalViewsLabel: String,
    val reelsTotalLikesLabel: String,
    val reelsPublishReelFromPageBtn: String,
    val reelsCommentsHeaderPrefix: String,
    val reelsCommentInputHint: String,
    val reelsCommentsEmpty: String,
    val reelsViewsSuffix: String,
    val reelsLikesSuffix: String,
    val reelsFetchingCloudVideo: String,
    val reelsBufferingVideo: String,
    val reelsVideoLoadFailed: String,
    val reelsRetryVideoBtn: String,
    val reelsNeedVideoOrCaption: String,
    // Auth Extras
    val authForgotPassword: String,
    val authOrDivider: String,
    val authResetTitle: String,
    val authResetPrompt: String,
    val authResetSentPrefix: String,
    val authEmailProviderDisabledDebug: String,
    val authEmailProviderDisabledRelease: String,
    val authBrowserGoogleSignIn: String,
    val authAddGoogleAccountBtn: String,
    val authCredentialCancelledNotice: String,
    // WebRTC Errors & Warnings
    val webrtcPreviousCallEnding: String,
    val webrtcServiceUnavailable: String,
    val webrtcNetworkError: String,
    val webrtcRateLimitExceeded: String,
    val webrtcNoAnswer: String,
    val webrtcAudioCameraInitFailed: String,
    val webrtcCallDeclined: String,
    val webrtcPeerConnectionFailed: String,
    val webrtcNetworkReconnecting: String,
    val webrtcResyncingConnection: String,
    val webrtcCallGenericError: String,
    val webrtcAcceptFailed: String,
    // Group removal, friend request cancel, username, Reels & Settings sections
    val chatGroupRemoveMemberBtn: String,
    val chatGroupLeaveBtn: String,
    val chatGroupAdminBadge: String,
    val chatGroupMemberRemoved: String,
    val chatGroupLeftSuccess: String,
    val chatGroupConfirmRemoveTitle: String,
    val chatGroupConfirmRemoveDesc: String,
    val chatGroupConfirmLeaveDesc: String,
    val chatReplySelfName: String,
    val friendsCancelRequestBtn: String,
    val friendsRequestCancelledMsg: String,
    val profileUsernameLabel: String,
    val profileUsernamePlaceholder: String,
    val profileUsernameInvalid: String,
    val profileUsernameTaken: String,
    val reelsFollowBtn: String,
    val reelsFollowingBtn: String,
    val reelsReportBtn: String,
    val reelsReportSubmitted: String,
    val reelsDeletedMsg: String,
    val reelsDeleteConfirmTitle: String,
    val reelsDeleteConfirmBody: String,
    val reelsCommentsSyncing: String,
    val settingsTabAccount: String,
    val settingsTabAppearance: String,
    val settingsTabPrivacy: String,
    val settingsTabNotifications: String,
    val settingsTabSecurity: String,
    val settingsPrivacyHeader: String,
    val settingsShowOnlineTitle: String,
    val settingsShowOnlineDesc: String,
    val settingsShowLastSeenTitle: String,
    val settingsShowLastSeenDesc: String,
    val settingsShowReadReceiptsTitle: String,
    val settingsShowReadReceiptsDesc: String,
    val settingsPhoneDiscoverableTitle: String,
    val settingsPhoneDiscoverableDesc: String,
    val settingsPushMessagesTitle: String,
    val settingsPushMessagesDesc: String,
    val settingsPushCallsTitle: String,
    val settingsPushCallsDesc: String,
    val settingsSecurityHeader: String,
    val settingsEmailVerifiedBadge: String,
    val settingsEmailUnverifiedBadge: String,
    val settingsSendPasswordResetBtn: String,
    val settingsPasswordResetSent: String,
    val settingsSwitchAccountBtn: String,
    val settingsLanguageAppliedMsg: String,
    val callsWebRtcActiveNotice: String,
    val contactsBackendMatchNote: String
)

data class ImiMasterStrings(
    val previewBuildBadge: String,
    val authSkipPreviewBtn: String,
    val authTabsSummaryLine: String,
    val callsWebRtcActiveHeadline: String,
    val e2eeBadgeVerified: String,
    val e2eeBadgeActive: String,
    val e2eeSheetTitle: String,
    val e2eeSheetSubtitle: String,
    val e2eeMyKeyLabel: String,
    val e2eePeerKeyLabel: String,
    val e2eePairFingerprintLabel: String,
    val e2eeExchangeKeysBtn: String,
    val e2eeMarkVerifiedBtn: String,
    val e2eeVerifiedDoneLabel: String,
    val e2eeEncryptedPlaceholder: String,
    val voiceRecordingNow: String,
    val voiceStopBtn: String,
    val voicePlayBtn: String,
    val voicePauseBtn: String,
    val voiceSendBtn: String,
    val voicePermissionDenied: String,
    val voiceReadyLabel: String,
    val settingsTabCalls: String,
    val settingsTabVideo: String,
    val callsSettingsHeader: String,
    val callsDefaultRouteTitle: String,
    val callsRouteEarpiece: String,
    val callsRouteSpeaker: String,
    val callsRouteBluetooth: String,
    val callsVibrateRingTitle: String,
    val callsVibrateRingDesc: String,
    val callsLowDataTitle: String,
    val callsLowDataDesc: String,
    val callsBluetoothPermissionNeeded: String,
    val videoSettingsHeader: String,
    val videoQualityTitle: String,
    val videoAutoplayMuteTitle: String,
    val videoAutoplayMuteDesc: String,
    val videoWifiOnlyPreloadTitle: String,
    val videoWifiOnlyPreloadDesc: String,
    val videoCacheSizeLabel: String,
    val videoClearCacheBtn: String,
    val videoCacheClearedMsg: String,
    val reelsTrimRangeLabel: String,
    val reelsQualityPresetLabel: String,
    val reelsAutoThumbnailLabel: String,
    val reelsProcessingVideoLabel: String,
    val reelsBookmarkBtn: String,
    val reelsBookmarkedBtn: String,
    val reelsSavedReelsSection: String,
    val reelsNoSavedYet: String,
    val reelsDownloadBtn: String,
    val reelsDownloadSuccess: String,
    val reelsDownloadFailed: String,
    val reelsSmartFeedBadge: String,
    val contactsConsentTitle: String,
    val contactsConsentBody: String,
    val contactsConsentGrantBtn: String,
    val phoneSyncedCloudBadge: String,
    val phoneLocalOnlyBadge: String,
    val e2eeSendFailedError: String,
    val chatsDirectPhoneSearchHint: String,
    val authGoogleConfigError: String,
    val authWithPhoneBtn: String,
    val authPhoneTitle: String,
    val authPhoneSendCodeBtn: String,
    val authPhoneCodeHint: String,
    val authPhoneVerifyBtn: String,
    val authPhoneResendBtn: String,
    val authPhoneCodeSentNotice: String,
    val authPhoneVerifyPhoneFirstNotice: String,
    val chatRoomEditMsgAction: String,
    val chatRoomEditedBadge: String,
    val chatRoomSaveEditBtn: String,
    val reelsVideoUrlLabel: String,
    val reelsVideoUrlHint: String,
    val reelsPublishUrlBtn: String,
    val reelsInvalidVideoUrlError: String,
    val reelsPublishedSuccessMsg: String,
    val reelsOptionalUrlToggle: String,
    val phoneBoundToEmailNotice: String,
    val phoneBoundBadge: String,
    val phoneFoundBadge: String,
    val phoneOnboardingMandatoryNote: String,
    val phoneSearchDirectBadge: String,
    val phoneChooseCountryTitle: String,
    val phoneSearchCountryPlaceholder: String,
    val phoneFormatDisclosureNote: String,
    val phoneConfirmLabel: String,
    val phoneMismatchError: String,
    val phoneAlreadyInUseError: String,
    val phoneAvailabilityCheckError: String,
    val phoneSearchInvalidNumberFeedback: String,
    val settingsExportDataBtn: String,
    val settingsExportDataSuccess: String
)

data class ImiFeatureStrings(
    // Auth & Phone Onboarding
    val authSignInTab: String,
    val authRegisterTab: String,
    val authGmailHint: String,
    val authPasswordHint: String,
    val authDisplayNameHint: String,
    val authRememberEmail: String,
    val authSubmitSignIn: String,
    val authSubmitRegister: String,
    val authWithGoogle: String,
    val authCheckingSession: String,
    val authInvalidEmailOrPassword: String,
    val authGmailOnlyError: String,
    val authNeedDisplayName: String,
    val authGoogleNoAccount: String,
    val authGoogleErrorPrefix: String,
    val authVerificationSentNotice: String,
    val authDebugUnconfiguredNotice: String,
    val authReleaseUnconfiguredNotice: String,
    val authLanguageSelectorLabel: String,
    val authSessionExpiredNotice: String,
    val authEmailVerificationRequiredNotice: String,
    val authResendVerificationBtn: String,
    val phoneOnboardingTitle: String,
    val phoneOnboardingBody: String,
    val phoneOnboardingLabel: String,
    val phoneOnboardingPlaceholder: String,
    val phoneOnboardingInvalid: String,
    val phoneOnboardingSaveBtn: String,
    val phoneOnboardingSkipBtn: String,
    // Media Picker, Preview & Spark Upload
    val pickImageFromGalleryBtn: String,
    val pickVideoFromGalleryBtn: String,
    val pickMediaFromGalleryBtn: String,
    val changeMediaBtn: String,
    val clearMediaBtn: String,
    val localPreviewHeader: String,
    val localVideoPreviewHeader: String,
    val fileNameLabel: String,
    val fileSizeLabel: String,
    val fileDurationLabel: String,
    val mimeTypeLabel: String,
    val playPreviewBtn: String,
    val pausePreviewBtn: String,
    val uploadAndPublishBtn: String,
    val uploadingProgressLabel: String,
    val keepLocalPreviewBtn: String,
    val mediaErrorUnreadable: String,
    val mediaErrorInvalidMimeImage: String,
    val mediaErrorInvalidMimeVideo: String,
    val mediaErrorTooLargeImage: String,
    val mediaErrorTooLargeVideo: String,
    val mediaErrorOffline: String,
    val sparkMediaBlockerTitle: String,
    val sparkMediaBlockerBody: String,
    val avatarPreviewTitle: String,
    val avatarPreviewSubtitle: String,
    val chatMediaPreviewTitle: String,
    val chatMediaPreviewSubtitle: String,
    val statusTextOnlySparkNote: String,
    val reelsSparkUploadNote: String,
    val chatsSearchHintWithUid: String,
    val chatsSuggestedUsersHeader: String,
    val chatsAlreadyFriendBadge: String,
    // Calls & Registered Contacts Matching
    val callsHeader: String,
    val callsSubtitle: String,
    val registeredPhoneNames: String,
    val webrtcNoticeHeadline: String,
    val webrtcNoticeDesc: String,
    val searchContactsPlaceholder: String,
    val showContactsPermissionBtn: String,
    val directPhoneCall: String,
    val inviteFriend: String,
    val callHistoryHeader: String,
    val noCallsHistory: String,
    val contactsPrivacyNotice: String,
    val contactsPermissionDeniedError: String,
    val contactsNoMatchesTitle: String,
    val contactsNoMatchesBody: String,
    val contactsNoMatchesSparkNote: String,
    val contactsVerifiedBadge: String,
    val contactsScannedCountPrefix: String,
    val contactsPhoneMatchTab: String,
    val contactsSearchUsersTab: String,
    val callsVoiceCallMode: String,
    val callsVideoCallMode: String,
    val callsStatusRinging: String,
    val callsStatusConnecting: String,
    val callsStatusConnected: String,
    val callsStatusDeclined: String,
    val callsStatusMissed: String,
    val callsStatusFailed: String,
    val callsStatusEnded: String,
    val callsSecureWebRtcLabel: String,
    // Profile & Settings
    val profileAndSettingsTitle: String,
    val appearanceAndThemeTitle: String,
    val themeLightLabel: String,
    val themeDarkLabel: String,
    val themeSystemLabel: String,
    val phoneSettingsTitle: String,
    val noPhoneAddedYet: String,
    val languagesCardTitle: String,
    val languagesCardSubtitle: String,
    val languageSystemAutoLabel: String,
    val academyCardTitle: String,
    val academyCardSubtitle: String,
    val openAcademyBtn: String,
    val displayNameLabel: String,
    val cityLabel: String,
    val bioLabel: String,
    val languagesListLabel: String,
    val saveProfileCloudBtn: String,
    val notificationsHeader: String,
    val noNotifications: String,
    val blockedUsersHeader: String,
    val unblockBtn: String,
    val signOutBtn: String,
    val deleteAccountBtn: String,
    val profileSavedSuccess: String,
    val profileAvatarTapHint: String,
    val profileEditPhoneBtn: String,
    val profileAddPhoneBtn: String,
    val profileDeleteAccountTitle: String,
    val profileDeleteAccountDesc: String,
    val profileNoBlockedUsers: String,
    val profileMarkAllReadBtn: String,
    val profileCopyUidBtn: String,
    val profileUidCopied: String,
    val profileAccountDeletedMsg: String,
    val profileRoleAdmin: String,
    val profileRoleStudent: String,
    // Academy
    val academyTitle: String,
    val academySubtitle: String,
    val academyLevelsHeader: String,
    val academyLiveTab: String,
    val academyTeachersTab: String,
    val academyHierarchyTab: String,
    val academyNotPublishedYet: String,
    val academyNoPublishedLevelsDesc: String,
    val academyNoPublishedChildrenDesc: String,
    val academyNoLessonsDesc: String,
    val academyContentPreparingTitle: String,
    val academyContentPreparingBody: String,
    val academyStartLiveBtn: String,
    val academyCreateTeacherPageBtn: String,
    val academyCreateTeacherTitle: String,
    val academyMandatoryPageHeadline: String,
    val academyTeacherNameLabel: String,
    val academyTeacherBioLabel: String,
    val academyTeacherSubjectsLabel: String,
    val academyTeacherLevelsLabel: String,
    val academySaveTeacherPageBtn: String,
    val academyLiveStudioTitle: String,
    val academyLiveGoLiveBtn: String,
    val academyLiveEndBtn: String,
    val academyPendingDecisionSection: String,
    val academySaveVideoToPageBtn: String,
    val academyRemoveVideoBtn: String,
    val academyRemoveVideoConfirmTitle: String,
    val academyRemoveVideoConfirmBody: String,
    val academyLiveWatchOpenUrlBtn: String,
    val academyNoLiveSessions: String,
    val academyNoTeachersYet: String,
    val academyUpcomingLiveTab: String,
    val academySavedVideosTab: String,
    val academyTeacherHeadlineDefault: String,
    val academyLiveStatusScheduled: String,
    val academyLiveStatusLive: String,
    val academyLiveStatusEnded: String,
    val academyVideoOriginLive: String,
    val academyVideoOriginUpload: String,
    val academyVideoStatePending: String,
    val academyVideoStateSaved: String,
    val academyVideoStateRemoved: String,
    val academyReactionLike: String,
    val academyReactionHeart: String,
    val academyReactionUseful: String,
    val academyReactionQuestion: String,
    val academyServerErrorFallback: String,
    val academyDryRunLabel: String,
    val academyContentAgreementLabel: String,
    val academyChildSafetyAgreementLabel: String,
    val academyLessonsTab: String,
    val academyLessonsCatalogTitle: String,
    val academyLessonsCatalogSubtitle: String,
    val academyLessonsSearchHint: String,
    val academyLessonObjectivesTitle: String,
    val academyLessonExplanationTitle: String,
    val academyLessonExamplesTitle: String,
    val academyLessonExercisesTitle: String,
    val academyLessonSummaryTitle: String,
    val academyShowAnswerBtn: String,
    val academyHideAnswerBtn: String,
    val academyShowAllAnswersBtn: String,
    val academyHideAllAnswersBtn: String,
    val academyDraftReviewBadge: String,
    val academyPreviousLessonBtn: String,
    val academyNextLessonBtn: String,
    val academyUnitsCountSuffix: String,
    val academyLessonsCountSuffix: String,
    val academyOpenLessonsBtn: String,
    val academyAllSubjectsChip: String,
    val academySubjectsCountSuffix: String,
    // Developer Preview & WebRTC Overlay
    val previewBannerTitle: String,
    val previewDisclaimer: String,
    val previewDownloadBtn: String,
    val previewActionsBtn: String,
    val previewExitBtn: String,
    val localPreviewExploreBtn: String,
    val localPreviewHeaderTitle: String,
    val localPreviewScopeNote: String,
    val webrtcIncomingAudio: String,
    val webrtcIncomingVideo: String,
    val webrtcCalling: String,
    val webrtcConnecting: String,
    val webrtcConnected: String,
    val webrtcEnding: String,
    val webrtcAnswerBtn: String,
    val webrtcDeclineBtn: String,
    val webrtcEndCallBtn: String,
    val webrtcMuteMic: String,
    val webrtcSpeakerLabel: String,
    val webrtcCameraLabel: String,
    val webrtcPermissionNeeded: String,
    val webrtcReturnToCallPrefix: String,
    val webrtcFirstCallTitle: String,
    val webrtcFirstCallBody: String,
    // Notifications
    val notifChannelMessagesName: String,
    val notifChannelMessagesDesc: String,
    val notifChannelCallsName: String,
    val notifChannelCallsDesc: String,
    val notifChannelAcademyName: String,
    val notifChannelAcademyDesc: String,
    val notifMeName: String,
    val notifDefaultSenderName: String,
    val notifDefaultNewMessage: String,
    val notifReplyAction: String,
    val notifReplyHint: String,
    val notifMarkReadAction: String,
    val notifDeclineCallAction: String,
    val notifIncomingVideoSubtitle: String,
    val reelsNotInterestedBtn: String,
    val reelsNotInterestedFeedback: String
)

@Immutable
class ImiStrings(
    val core: ImiCoreStrings,
    val feature: ImiFeatureStrings,
    val master: ImiMasterStrings
) {
    val language: AppLanguage = core.language
    val navChats: String = core.navChats
    val navStatus: String = core.navStatus
    val navReels: String = core.navReels
    val navCalls: String = core.navCalls
    val navProfile: String = core.navProfile
    val navAcademy: String = core.navAcademy
    val appName: String = core.appName
    val offlineBanner: String = core.offlineBanner
    val close: String = core.close
    val cancel: String = core.cancel
    val confirm: String = core.confirm
    val save: String = core.save
    val edit: String = core.edit
    val add: String = core.add
    val back: String = core.back
    val share: String = core.share
    val delete: String = core.delete
    val search: String = core.search
    val todayLabel: String = core.todayLabel
    val yesterdayLabel: String = core.yesterdayLabel
    val nextBtn: String = core.nextBtn
    val retryBtn: String = core.retryBtn
    val loadingLabel: String = core.loadingLabel
    val okBtn: String = core.okBtn
    val sendBtn: String = core.sendBtn
    val refreshBtn: String = core.refreshBtn
    val clearBtn: String = core.clearBtn
    val removeBtn: String = core.removeBtn
    val continueBtn: String = core.continueBtn
    val skipBtn: String = core.skipBtn
    val allChats: String = core.allChats
    val unreadChats: String = core.unreadChats
    val groupsOnly: String = core.groupsOnly
    val startConversation: String = core.startConversation
    val newGroup: String = core.newGroup
    val friendsAndRequests: String = core.friendsAndRequests
    val noChatsTitle: String = core.noChatsTitle
    val noChatsDesc: String = core.noChatsDesc
    val startChatOrAddFriend: String = core.startChatOrAddFriend
    val typeMessage: String = core.typeMessage
    val sendLocation: String = core.sendLocation
    val recordVoice: String = core.recordVoice
    val attachMedia: String = core.attachMedia
    val onlineNow: String = core.onlineNow
    val typingNow: String = core.typingNow
    val offlineNow: String = core.offlineNow
    val membersCount: String = core.membersCount
    val audioCallTitle: String = core.audioCallTitle
    val videoCallTitle: String = core.videoCallTitle
    val openInMaps: String = core.openInMaps
    val voiceMessageLabel: String = core.voiceMessageLabel
    val videoAttachmentLabel: String = core.videoAttachmentLabel
    val attachmentUnavailableLabel: String = core.attachmentUnavailableLabel
    val chatsFilterEmpty: String = core.chatsFilterEmpty
    val chatsGroupBadge: String = core.chatsGroupBadge
    val chatsDirectSubtitle: String = core.chatsDirectSubtitle
    val chatsSearchTitle: String = core.chatsSearchTitle
    val chatsSearchPlaceholder: String = core.chatsSearchPlaceholder
    val chatsSearchEmpty: String = core.chatsSearchEmpty
    val chatsSendFriendRequestBtn: String = core.chatsSendFriendRequestBtn
    val chatsRequestSentLabel: String = core.chatsRequestSentLabel
    val chatsNewGroupTitle: String = core.chatsNewGroupTitle
    val chatsGroupNameLabel: String = core.chatsGroupNameLabel
    val chatsSelectFriendsLabel: String = core.chatsSelectFriendsLabel
    val chatsCreateGroupBtn: String = core.chatsCreateGroupBtn
    val chatsFriendsModalTitle: String = core.chatsFriendsModalTitle
    val chatsReceivedRequests: String = core.chatsReceivedRequests
    val chatsSentRequests: String = core.chatsSentRequests
    val chatsMyFriends: String = core.chatsMyFriends
    val chatsAcceptBtn: String = core.chatsAcceptBtn
    val chatsRejectBtn: String = core.chatsRejectBtn
    val chatsNoFriendsYet: String = core.chatsNoFriendsYet
    val chatsNoPendingRequests: String = core.chatsNoPendingRequests
    val chatRoomQueuedOffline: String = core.chatRoomQueuedOffline
    val chatRoomLocationPermission: String = core.chatRoomLocationPermission
    val chatRoomLocationUnavailable: String = core.chatRoomLocationUnavailable
    val chatRoomVoiceSoon: String = core.chatRoomVoiceSoon
    val chatRoomReplyLabel: String = core.chatRoomReplyLabel
    val chatRoomCancelReply: String = core.chatRoomCancelReply
    val chatRoomDeleteForMe: String = core.chatRoomDeleteForMe
    val chatRoomDeleteMsgConfirm: String = core.chatRoomDeleteMsgConfirm
    val chatRoomReportUser: String = core.chatRoomReportUser
    val chatRoomBlockUser: String = core.chatRoomBlockUser
    val chatRoomGroupInfoTitle: String = core.chatRoomGroupInfoTitle
    val statusTitle: String = core.statusTitle
    val statusSubtitle: String = core.statusSubtitle
    val newStatusPrompt: String = core.newStatusPrompt
    val publishStatusBtn: String = core.publishStatusBtn
    val myActiveStatuses: String = core.myActiveStatuses
    val friendsStatuses: String = core.friendsStatuses
    val noOwnStatuses: String = core.noOwnStatuses
    val noFriendsStatuses: String = core.noFriendsStatuses
    val statusHoursSuffix: String = core.statusHoursSuffix
    val statusMyLabel: String = core.statusMyLabel
    val statusAddBadgeDesc: String = core.statusAddBadgeDesc
    val statusWriteFirstError: String = core.statusWriteFirstError
    val statusAddedSuccess: String = core.statusAddedSuccess
    val statusDeletedSuccess: String = core.statusDeletedSuccess
    val reelsForYou: String = core.reelsForYou
    val postReelBtn: String = core.postReelBtn
    val noReelsTitle: String = core.noReelsTitle
    val noReelsDesc: String = core.noReelsDesc
    val originalAudioLabel: String = core.originalAudioLabel
    val commentsLabel: String = core.commentsLabel
    val likeLabel: String = core.likeLabel
    val soundLabel: String = core.soundLabel
    val muteLabel: String = core.muteLabel
    val approvedLabel: String = core.approvedLabel
    val pendingLabel: String = core.pendingLabel
    val reelsCreatePageTitle: String = core.reelsCreatePageTitle
    val reelsEditPageTitle: String = core.reelsEditPageTitle
    val reelsHandleLabel: String = core.reelsHandleLabel
    val reelsHandleHint: String = core.reelsHandleHint
    val reelsHandleMinLengthError: String = core.reelsHandleMinLengthError
    val reelsCreatorBioLabel: String = core.reelsCreatorBioLabel
    val reelsCreatePageSubmit: String = core.reelsCreatePageSubmit
    val reelsEditPageSubmit: String = core.reelsEditPageSubmit
    val reelsUploadTitle: String = core.reelsUploadTitle
    val reelsPublishingAsPrefix: String = core.reelsPublishingAsPrefix
    val reelsCaptionLabel: String = core.reelsCaptionLabel
    val reelsCaptionHint: String = core.reelsCaptionHint
    val reelsEditMyPageBtn: String = core.reelsEditMyPageBtn
    val reelsMyPageBtn: String = core.reelsMyPageBtn
    val reelsMyPageTitle: String = core.reelsMyPageTitle
    val reelsMyReelsCountLabel: String = core.reelsMyReelsCountLabel
    val reelsTotalViewsLabel: String = core.reelsTotalViewsLabel
    val reelsTotalLikesLabel: String = core.reelsTotalLikesLabel
    val reelsPublishReelFromPageBtn: String = core.reelsPublishReelFromPageBtn
    val reelsCommentsHeaderPrefix: String = core.reelsCommentsHeaderPrefix
    val reelsCommentInputHint: String = core.reelsCommentInputHint
    val reelsCommentsEmpty: String = core.reelsCommentsEmpty
    val reelsViewsSuffix: String = core.reelsViewsSuffix
    val reelsLikesSuffix: String = core.reelsLikesSuffix
    val reelsFetchingCloudVideo: String = core.reelsFetchingCloudVideo
    val reelsBufferingVideo: String = core.reelsBufferingVideo
    val reelsVideoLoadFailed: String = core.reelsVideoLoadFailed
    val reelsRetryVideoBtn: String = core.reelsRetryVideoBtn
    val reelsNeedVideoOrCaption: String = core.reelsNeedVideoOrCaption
    val authForgotPassword: String = core.authForgotPassword
    val authOrDivider: String = core.authOrDivider
    val authResetTitle: String = core.authResetTitle
    val authResetPrompt: String = core.authResetPrompt
    val authResetSentPrefix: String = core.authResetSentPrefix
    val authEmailProviderDisabledDebug: String = core.authEmailProviderDisabledDebug
    val authEmailProviderDisabledRelease: String = core.authEmailProviderDisabledRelease
    val authBrowserGoogleSignIn: String = core.authBrowserGoogleSignIn
    val authAddGoogleAccountBtn: String = core.authAddGoogleAccountBtn
    val authCredentialCancelledNotice: String = core.authCredentialCancelledNotice
    val webrtcPreviousCallEnding: String = core.webrtcPreviousCallEnding
    val webrtcServiceUnavailable: String = core.webrtcServiceUnavailable
    val webrtcNetworkError: String = core.webrtcNetworkError
    val webrtcRateLimitExceeded: String = core.webrtcRateLimitExceeded
    val webrtcNoAnswer: String = core.webrtcNoAnswer
    val webrtcAudioCameraInitFailed: String = core.webrtcAudioCameraInitFailed
    val webrtcCallDeclined: String = core.webrtcCallDeclined
    val webrtcPeerConnectionFailed: String = core.webrtcPeerConnectionFailed
    val webrtcNetworkReconnecting: String = core.webrtcNetworkReconnecting
    val webrtcResyncingConnection: String = core.webrtcResyncingConnection
    val webrtcCallGenericError: String = core.webrtcCallGenericError
    val webrtcAcceptFailed: String = core.webrtcAcceptFailed

    val authSignInTab: String = feature.authSignInTab
    val authRegisterTab: String = feature.authRegisterTab
    val authGmailHint: String = feature.authGmailHint
    val authPasswordHint: String = feature.authPasswordHint
    val authDisplayNameHint: String = feature.authDisplayNameHint
    val authRememberEmail: String = feature.authRememberEmail
    val authSubmitSignIn: String = feature.authSubmitSignIn
    val authSubmitRegister: String = feature.authSubmitRegister
    val authWithGoogle: String = feature.authWithGoogle
    val authCheckingSession: String = feature.authCheckingSession
    val authInvalidEmailOrPassword: String = feature.authInvalidEmailOrPassword
    val authGmailOnlyError: String = feature.authGmailOnlyError
    val authNeedDisplayName: String = feature.authNeedDisplayName
    val authGoogleNoAccount: String = feature.authGoogleNoAccount
    val authGoogleErrorPrefix: String = feature.authGoogleErrorPrefix
    val authVerificationSentNotice: String = feature.authVerificationSentNotice
    val authDebugUnconfiguredNotice: String = feature.authDebugUnconfiguredNotice
    val authReleaseUnconfiguredNotice: String = feature.authReleaseUnconfiguredNotice
    val authLanguageSelectorLabel: String = feature.authLanguageSelectorLabel
    val authSessionExpiredNotice: String = feature.authSessionExpiredNotice
    val authEmailVerificationRequiredNotice: String = feature.authEmailVerificationRequiredNotice
    val authResendVerificationBtn: String = feature.authResendVerificationBtn
    val phoneOnboardingTitle: String = feature.phoneOnboardingTitle
    val phoneOnboardingBody: String = feature.phoneOnboardingBody
    val phoneOnboardingLabel: String = feature.phoneOnboardingLabel
    val phoneOnboardingPlaceholder: String = feature.phoneOnboardingPlaceholder
    val phoneOnboardingInvalid: String = feature.phoneOnboardingInvalid
    val phoneOnboardingSaveBtn: String = feature.phoneOnboardingSaveBtn
    val phoneOnboardingSkipBtn: String = feature.phoneOnboardingSkipBtn
    val pickImageFromGalleryBtn: String = feature.pickImageFromGalleryBtn
    val pickVideoFromGalleryBtn: String = feature.pickVideoFromGalleryBtn
    val pickMediaFromGalleryBtn: String = feature.pickMediaFromGalleryBtn
    val changeMediaBtn: String = feature.changeMediaBtn
    val clearMediaBtn: String = feature.clearMediaBtn
    val localPreviewHeader: String = feature.localPreviewHeader
    val localVideoPreviewHeader: String = feature.localVideoPreviewHeader
    val fileNameLabel: String = feature.fileNameLabel
    val fileSizeLabel: String = feature.fileSizeLabel
    val fileDurationLabel: String = feature.fileDurationLabel
    val mimeTypeLabel: String = feature.mimeTypeLabel
    val playPreviewBtn: String = feature.playPreviewBtn
    val pausePreviewBtn: String = feature.pausePreviewBtn
    val uploadAndPublishBtn: String = feature.uploadAndPublishBtn
    val uploadingProgressLabel: String = feature.uploadingProgressLabel
    val keepLocalPreviewBtn: String = feature.keepLocalPreviewBtn
    val mediaErrorUnreadable: String = feature.mediaErrorUnreadable
    val mediaErrorInvalidMimeImage: String = feature.mediaErrorInvalidMimeImage
    val mediaErrorInvalidMimeVideo: String = feature.mediaErrorInvalidMimeVideo
    val mediaErrorTooLargeImage: String = feature.mediaErrorTooLargeImage
    val mediaErrorTooLargeVideo: String = feature.mediaErrorTooLargeVideo
    val mediaErrorOffline: String = feature.mediaErrorOffline
    val sparkMediaBlockerTitle: String = feature.sparkMediaBlockerTitle
    val sparkMediaBlockerBody: String = feature.sparkMediaBlockerBody
    val avatarPreviewTitle: String = feature.avatarPreviewTitle
    val avatarPreviewSubtitle: String = feature.avatarPreviewSubtitle
    val chatMediaPreviewTitle: String = feature.chatMediaPreviewTitle
    val chatMediaPreviewSubtitle: String = feature.chatMediaPreviewSubtitle
    val statusTextOnlySparkNote: String = feature.statusTextOnlySparkNote
    val reelsSparkUploadNote: String = feature.reelsSparkUploadNote
    val chatsSearchHintWithUid: String = feature.chatsSearchHintWithUid
    val chatsSuggestedUsersHeader: String = feature.chatsSuggestedUsersHeader
    val chatsAlreadyFriendBadge: String = feature.chatsAlreadyFriendBadge
    val callsHeader: String = feature.callsHeader
    val callsSubtitle: String = feature.callsSubtitle
    val registeredPhoneNames: String = feature.registeredPhoneNames
    val webrtcNoticeHeadline: String = feature.webrtcNoticeHeadline
    val webrtcNoticeDesc: String = feature.webrtcNoticeDesc
    val searchContactsPlaceholder: String = feature.searchContactsPlaceholder
    val showContactsPermissionBtn: String = feature.showContactsPermissionBtn
    val directPhoneCall: String = feature.directPhoneCall
    val inviteFriend: String = feature.inviteFriend
    val callHistoryHeader: String = feature.callHistoryHeader
    val noCallsHistory: String = feature.noCallsHistory
    val contactsPrivacyNotice: String = feature.contactsPrivacyNotice
    val contactsPermissionDeniedError: String = feature.contactsPermissionDeniedError
    val contactsNoMatchesTitle: String = feature.contactsNoMatchesTitle
    val contactsNoMatchesBody: String = feature.contactsNoMatchesBody
    val contactsNoMatchesSparkNote: String = feature.contactsNoMatchesSparkNote
    val contactsVerifiedBadge: String = feature.contactsVerifiedBadge
    val contactsScannedCountPrefix: String = feature.contactsScannedCountPrefix
    val contactsPhoneMatchTab: String = feature.contactsPhoneMatchTab
    val contactsSearchUsersTab: String = feature.contactsSearchUsersTab
    val callsVoiceCallMode: String = feature.callsVoiceCallMode
    val callsVideoCallMode: String = feature.callsVideoCallMode
    val callsStatusRinging: String = feature.callsStatusRinging
    val callsStatusConnecting: String = feature.callsStatusConnecting
    val callsStatusConnected: String = feature.callsStatusConnected
    val callsStatusDeclined: String = feature.callsStatusDeclined
    val callsStatusMissed: String = feature.callsStatusMissed
    val callsStatusFailed: String = feature.callsStatusFailed
    val callsStatusEnded: String = feature.callsStatusEnded
    val callsSecureWebRtcLabel: String = feature.callsSecureWebRtcLabel
    val profileAndSettingsTitle: String = feature.profileAndSettingsTitle
    val appearanceAndThemeTitle: String = feature.appearanceAndThemeTitle
    val themeLightLabel: String = feature.themeLightLabel
    val themeDarkLabel: String = feature.themeDarkLabel
    val themeSystemLabel: String = feature.themeSystemLabel
    val phoneSettingsTitle: String = feature.phoneSettingsTitle
    val noPhoneAddedYet: String = feature.noPhoneAddedYet
    val languagesCardTitle: String = feature.languagesCardTitle
    val languagesCardSubtitle: String = feature.languagesCardSubtitle
    val languageSystemAutoLabel: String = feature.languageSystemAutoLabel
    val academyCardTitle: String = feature.academyCardTitle
    val academyCardSubtitle: String = feature.academyCardSubtitle
    val openAcademyBtn: String = feature.openAcademyBtn
    val displayNameLabel: String = feature.displayNameLabel
    val cityLabel: String = feature.cityLabel
    val bioLabel: String = feature.bioLabel
    val languagesListLabel: String = feature.languagesListLabel
    val saveProfileCloudBtn: String = feature.saveProfileCloudBtn
    val notificationsHeader: String = feature.notificationsHeader
    val noNotifications: String = feature.noNotifications
    val blockedUsersHeader: String = feature.blockedUsersHeader
    val unblockBtn: String = feature.unblockBtn
    val signOutBtn: String = feature.signOutBtn
    val deleteAccountBtn: String = feature.deleteAccountBtn
    val profileSavedSuccess: String = feature.profileSavedSuccess
    val profileAvatarTapHint: String = feature.profileAvatarTapHint
    val profileEditPhoneBtn: String = feature.profileEditPhoneBtn
    val profileAddPhoneBtn: String = feature.profileAddPhoneBtn
    val profileDeleteAccountTitle: String = feature.profileDeleteAccountTitle
    val profileDeleteAccountDesc: String = feature.profileDeleteAccountDesc
    val profileNoBlockedUsers: String = feature.profileNoBlockedUsers
    val profileMarkAllReadBtn: String = feature.profileMarkAllReadBtn
    val profileCopyUidBtn: String = feature.profileCopyUidBtn
    val profileUidCopied: String = feature.profileUidCopied
    val profileAccountDeletedMsg: String = feature.profileAccountDeletedMsg
    val profileRoleAdmin: String = feature.profileRoleAdmin
    val profileRoleStudent: String = feature.profileRoleStudent
    val academyTitle: String = feature.academyTitle
    val academySubtitle: String = feature.academySubtitle
    val academyLevelsHeader: String = feature.academyLevelsHeader
    val academyLiveTab: String = feature.academyLiveTab
    val academyTeachersTab: String = feature.academyTeachersTab
    val academyHierarchyTab: String = feature.academyHierarchyTab
    val academyNotPublishedYet: String = feature.academyNotPublishedYet
    val academyNoPublishedLevelsDesc: String = feature.academyNoPublishedLevelsDesc
    val academyNoPublishedChildrenDesc: String = feature.academyNoPublishedChildrenDesc
    val academyNoLessonsDesc: String = feature.academyNoLessonsDesc
    val academyContentPreparingTitle: String = feature.academyContentPreparingTitle
    val academyContentPreparingBody: String = feature.academyContentPreparingBody
    val academyStartLiveBtn: String = feature.academyStartLiveBtn
    val academyCreateTeacherPageBtn: String = feature.academyCreateTeacherPageBtn
    val academyCreateTeacherTitle: String = feature.academyCreateTeacherTitle
    val academyMandatoryPageHeadline: String = feature.academyMandatoryPageHeadline
    val academyTeacherNameLabel: String = feature.academyTeacherNameLabel
    val academyTeacherBioLabel: String = feature.academyTeacherBioLabel
    val academyTeacherSubjectsLabel: String = feature.academyTeacherSubjectsLabel
    val academyTeacherLevelsLabel: String = feature.academyTeacherLevelsLabel
    val academySaveTeacherPageBtn: String = feature.academySaveTeacherPageBtn
    val academyLiveStudioTitle: String = feature.academyLiveStudioTitle
    val academyLiveGoLiveBtn: String = feature.academyLiveGoLiveBtn
    val academyLiveEndBtn: String = feature.academyLiveEndBtn
    val academyPendingDecisionSection: String = feature.academyPendingDecisionSection
    val academySaveVideoToPageBtn: String = feature.academySaveVideoToPageBtn
    val academyRemoveVideoBtn: String = feature.academyRemoveVideoBtn
    val academyRemoveVideoConfirmTitle: String = feature.academyRemoveVideoConfirmTitle
    val academyRemoveVideoConfirmBody: String = feature.academyRemoveVideoConfirmBody
    val academyLiveWatchOpenUrlBtn: String = feature.academyLiveWatchOpenUrlBtn
    val academyNoLiveSessions: String = feature.academyNoLiveSessions
    val academyNoTeachersYet: String = feature.academyNoTeachersYet
    val academyUpcomingLiveTab: String = feature.academyUpcomingLiveTab
    val academySavedVideosTab: String = feature.academySavedVideosTab
    val academyTeacherHeadlineDefault: String = feature.academyTeacherHeadlineDefault
    val academyLiveStatusScheduled: String = feature.academyLiveStatusScheduled
    val academyLiveStatusLive: String = feature.academyLiveStatusLive
    val academyLiveStatusEnded: String = feature.academyLiveStatusEnded
    val academyVideoOriginLive: String = feature.academyVideoOriginLive
    val academyVideoOriginUpload: String = feature.academyVideoOriginUpload
    val academyVideoStatePending: String = feature.academyVideoStatePending
    val academyVideoStateSaved: String = feature.academyVideoStateSaved
    val academyVideoStateRemoved: String = feature.academyVideoStateRemoved
    val academyReactionLike: String = feature.academyReactionLike
    val academyReactionHeart: String = feature.academyReactionHeart
    val academyReactionUseful: String = feature.academyReactionUseful
    val academyReactionQuestion: String = feature.academyReactionQuestion
    val academyServerErrorFallback: String = feature.academyServerErrorFallback
    val academyDryRunLabel: String = feature.academyDryRunLabel
    val academyContentAgreementLabel: String = feature.academyContentAgreementLabel
    val academyChildSafetyAgreementLabel: String = feature.academyChildSafetyAgreementLabel
    val academyLessonsTab: String = feature.academyLessonsTab
    val academyLessonsCatalogTitle: String = feature.academyLessonsCatalogTitle
    val academyLessonsCatalogSubtitle: String = feature.academyLessonsCatalogSubtitle
    val academyLessonsSearchHint: String = feature.academyLessonsSearchHint
    val academyLessonObjectivesTitle: String = feature.academyLessonObjectivesTitle
    val academyLessonExplanationTitle: String = feature.academyLessonExplanationTitle
    val academyLessonExamplesTitle: String = feature.academyLessonExamplesTitle
    val academyLessonExercisesTitle: String = feature.academyLessonExercisesTitle
    val academyLessonSummaryTitle: String = feature.academyLessonSummaryTitle
    val academyShowAnswerBtn: String = feature.academyShowAnswerBtn
    val academyHideAnswerBtn: String = feature.academyHideAnswerBtn
    val academyShowAllAnswersBtn: String = feature.academyShowAllAnswersBtn
    val academyHideAllAnswersBtn: String = feature.academyHideAllAnswersBtn
    val academyDraftReviewBadge: String = feature.academyDraftReviewBadge
    val academyPreviousLessonBtn: String = feature.academyPreviousLessonBtn
    val academyNextLessonBtn: String = feature.academyNextLessonBtn
    val academyUnitsCountSuffix: String = feature.academyUnitsCountSuffix
    val academyLessonsCountSuffix: String = feature.academyLessonsCountSuffix
    val academyOpenLessonsBtn: String = feature.academyOpenLessonsBtn
    val academyAllSubjectsChip: String = feature.academyAllSubjectsChip
    val academySubjectsCountSuffix: String = feature.academySubjectsCountSuffix
    val previewBannerTitle: String = feature.previewBannerTitle
    val previewDisclaimer: String = feature.previewDisclaimer
    val previewDownloadBtn: String = feature.previewDownloadBtn
    val previewActionsBtn: String = feature.previewActionsBtn
    val previewExitBtn: String = feature.previewExitBtn
    val localPreviewExploreBtn: String = feature.localPreviewExploreBtn
    val localPreviewHeaderTitle: String = feature.localPreviewHeaderTitle
    val localPreviewScopeNote: String = feature.localPreviewScopeNote
    val webrtcIncomingAudio: String = feature.webrtcIncomingAudio
    val webrtcIncomingVideo: String = feature.webrtcIncomingVideo
    val webrtcCalling: String = feature.webrtcCalling
    val webrtcConnecting: String = feature.webrtcConnecting
    val webrtcConnected: String = feature.webrtcConnected
    val webrtcEnding: String = feature.webrtcEnding
    val webrtcAnswerBtn: String = feature.webrtcAnswerBtn
    val webrtcDeclineBtn: String = feature.webrtcDeclineBtn
    val webrtcEndCallBtn: String = feature.webrtcEndCallBtn
    val webrtcMuteMic: String = feature.webrtcMuteMic
    val webrtcSpeakerLabel: String = feature.webrtcSpeakerLabel
    val webrtcCameraLabel: String = feature.webrtcCameraLabel
    val webrtcPermissionNeeded: String = feature.webrtcPermissionNeeded
    val webrtcReturnToCallPrefix: String = feature.webrtcReturnToCallPrefix
    val webrtcFirstCallTitle: String = feature.webrtcFirstCallTitle
    val webrtcFirstCallBody: String = feature.webrtcFirstCallBody
    val notifChannelMessagesName: String = feature.notifChannelMessagesName
    val notifChannelMessagesDesc: String = feature.notifChannelMessagesDesc
    val notifChannelCallsName: String = feature.notifChannelCallsName
    val notifChannelCallsDesc: String = feature.notifChannelCallsDesc
    val notifChannelAcademyName: String = feature.notifChannelAcademyName
    val notifChannelAcademyDesc: String = feature.notifChannelAcademyDesc
    val notifMeName: String = feature.notifMeName
    val notifDefaultSenderName: String = feature.notifDefaultSenderName
    val notifDefaultNewMessage: String = feature.notifDefaultNewMessage
    val notifReplyAction: String = feature.notifReplyAction
    val notifReplyHint: String = feature.notifReplyHint
    val notifMarkReadAction: String = feature.notifMarkReadAction
    val notifDeclineCallAction: String = feature.notifDeclineCallAction
    val notifIncomingVideoSubtitle: String = feature.notifIncomingVideoSubtitle
    val chatGroupRemoveMemberBtn: String = core.chatGroupRemoveMemberBtn
    val chatGroupLeaveBtn: String = core.chatGroupLeaveBtn
    val chatGroupAdminBadge: String = core.chatGroupAdminBadge
    val chatGroupMemberRemoved: String = core.chatGroupMemberRemoved
    val chatGroupLeftSuccess: String = core.chatGroupLeftSuccess
    val chatGroupConfirmRemoveTitle: String = core.chatGroupConfirmRemoveTitle
    val chatGroupConfirmRemoveDesc: String = core.chatGroupConfirmRemoveDesc
    val chatGroupConfirmLeaveDesc: String = core.chatGroupConfirmLeaveDesc
    val chatReplySelfName: String = core.chatReplySelfName
    val friendsCancelRequestBtn: String = core.friendsCancelRequestBtn
    val friendsRequestCancelledMsg: String = core.friendsRequestCancelledMsg
    val profileUsernameLabel: String = core.profileUsernameLabel
    val profileUsernamePlaceholder: String = core.profileUsernamePlaceholder
    val profileUsernameInvalid: String = core.profileUsernameInvalid
    val profileUsernameTaken: String = core.profileUsernameTaken
    val reelsFollowBtn: String = core.reelsFollowBtn
    val reelsFollowingBtn: String = core.reelsFollowingBtn
    val reelsReportBtn: String = core.reelsReportBtn
    val reelsReportSubmitted: String = core.reelsReportSubmitted
    val reelsDeletedMsg: String = core.reelsDeletedMsg
    val reelsDeleteConfirmTitle: String = core.reelsDeleteConfirmTitle
    val reelsDeleteConfirmBody: String = core.reelsDeleteConfirmBody
    val reelsCommentsSyncing: String = core.reelsCommentsSyncing
    val settingsTabAccount: String = core.settingsTabAccount
    val settingsTabAppearance: String = core.settingsTabAppearance
    val settingsTabPrivacy: String = core.settingsTabPrivacy
    val settingsTabNotifications: String = core.settingsTabNotifications
    val settingsTabSecurity: String = core.settingsTabSecurity
    val settingsPrivacyHeader: String = core.settingsPrivacyHeader
    val settingsShowOnlineTitle: String = core.settingsShowOnlineTitle
    val settingsShowOnlineDesc: String = core.settingsShowOnlineDesc
    val settingsShowLastSeenTitle: String = core.settingsShowLastSeenTitle
    val settingsShowLastSeenDesc: String = core.settingsShowLastSeenDesc
    val settingsShowReadReceiptsTitle: String = core.settingsShowReadReceiptsTitle
    val settingsShowReadReceiptsDesc: String = core.settingsShowReadReceiptsDesc
    val settingsPhoneDiscoverableTitle: String = core.settingsPhoneDiscoverableTitle
    val settingsPhoneDiscoverableDesc: String = core.settingsPhoneDiscoverableDesc
    val settingsPushMessagesTitle: String = core.settingsPushMessagesTitle
    val settingsPushMessagesDesc: String = core.settingsPushMessagesDesc
    val settingsPushCallsTitle: String = core.settingsPushCallsTitle
    val settingsPushCallsDesc: String = core.settingsPushCallsDesc
    val settingsSecurityHeader: String = core.settingsSecurityHeader
    val settingsEmailVerifiedBadge: String = core.settingsEmailVerifiedBadge
    val settingsEmailUnverifiedBadge: String = core.settingsEmailUnverifiedBadge
    val settingsSendPasswordResetBtn: String = core.settingsSendPasswordResetBtn
    val settingsPasswordResetSent: String = core.settingsPasswordResetSent
    val settingsSwitchAccountBtn: String = core.settingsSwitchAccountBtn
    val settingsLanguageAppliedMsg: String = core.settingsLanguageAppliedMsg
    val callsWebRtcActiveNotice: String = core.callsWebRtcActiveNotice
    val contactsBackendMatchNote: String = core.contactsBackendMatchNote
    val previewBuildBadge: String = master.previewBuildBadge
    val authSkipPreviewBtn: String = master.authSkipPreviewBtn
    val authTabsSummaryLine: String = master.authTabsSummaryLine
    val callsWebRtcActiveHeadline: String = master.callsWebRtcActiveHeadline
    val e2eeBadgeVerified: String = master.e2eeBadgeVerified
    val e2eeBadgeActive: String = master.e2eeBadgeActive
    val e2eeSheetTitle: String = master.e2eeSheetTitle
    val e2eeSheetSubtitle: String = master.e2eeSheetSubtitle
    val e2eeMyKeyLabel: String = master.e2eeMyKeyLabel
    val e2eePeerKeyLabel: String = master.e2eePeerKeyLabel
    val e2eePairFingerprintLabel: String = master.e2eePairFingerprintLabel
    val e2eeExchangeKeysBtn: String = master.e2eeExchangeKeysBtn
    val e2eeMarkVerifiedBtn: String = master.e2eeMarkVerifiedBtn
    val e2eeVerifiedDoneLabel: String = master.e2eeVerifiedDoneLabel
    val e2eeEncryptedPlaceholder: String = master.e2eeEncryptedPlaceholder
    val voiceRecordingNow: String = master.voiceRecordingNow
    val voiceStopBtn: String = master.voiceStopBtn
    val voicePlayBtn: String = master.voicePlayBtn
    val voicePauseBtn: String = master.voicePauseBtn
    val voiceSendBtn: String = master.voiceSendBtn
    val voicePermissionDenied: String = master.voicePermissionDenied
    val voiceReadyLabel: String = master.voiceReadyLabel
    val settingsTabCalls: String = master.settingsTabCalls
    val settingsTabVideo: String = master.settingsTabVideo
    val callsSettingsHeader: String = master.callsSettingsHeader
    val callsDefaultRouteTitle: String = master.callsDefaultRouteTitle
    val callsRouteEarpiece: String = master.callsRouteEarpiece
    val callsRouteSpeaker: String = master.callsRouteSpeaker
    val callsRouteBluetooth: String = master.callsRouteBluetooth
    val callsVibrateRingTitle: String = master.callsVibrateRingTitle
    val callsVibrateRingDesc: String = master.callsVibrateRingDesc
    val callsLowDataTitle: String = master.callsLowDataTitle
    val callsLowDataDesc: String = master.callsLowDataDesc
    val callsBluetoothPermissionNeeded: String = master.callsBluetoothPermissionNeeded
    val videoSettingsHeader: String = master.videoSettingsHeader
    val videoQualityTitle: String = master.videoQualityTitle
    val videoAutoplayMuteTitle: String = master.videoAutoplayMuteTitle
    val videoAutoplayMuteDesc: String = master.videoAutoplayMuteDesc
    val videoWifiOnlyPreloadTitle: String = master.videoWifiOnlyPreloadTitle
    val videoWifiOnlyPreloadDesc: String = master.videoWifiOnlyPreloadDesc
    val videoCacheSizeLabel: String = master.videoCacheSizeLabel
    val videoClearCacheBtn: String = master.videoClearCacheBtn
    val videoCacheClearedMsg: String = master.videoCacheClearedMsg
    val reelsTrimRangeLabel: String = master.reelsTrimRangeLabel
    val reelsQualityPresetLabel: String = master.reelsQualityPresetLabel
    val reelsAutoThumbnailLabel: String = master.reelsAutoThumbnailLabel
    val reelsProcessingVideoLabel: String = master.reelsProcessingVideoLabel
    val reelsBookmarkBtn: String = master.reelsBookmarkBtn
    val reelsBookmarkedBtn: String = master.reelsBookmarkedBtn
    val reelsSavedReelsSection: String = master.reelsSavedReelsSection
    val reelsNoSavedYet: String = master.reelsNoSavedYet
    val reelsDownloadBtn: String = master.reelsDownloadBtn
    val reelsDownloadSuccess: String = master.reelsDownloadSuccess
    val reelsDownloadFailed: String = master.reelsDownloadFailed
    val reelsSmartFeedBadge: String = master.reelsSmartFeedBadge
    val contactsConsentTitle: String = master.contactsConsentTitle
    val contactsConsentBody: String = master.contactsConsentBody
    val contactsConsentGrantBtn: String = master.contactsConsentGrantBtn
    val phoneSyncedCloudBadge: String = master.phoneSyncedCloudBadge
    val phoneLocalOnlyBadge: String = master.phoneLocalOnlyBadge
    val e2eeSendFailedError: String = master.e2eeSendFailedError
    val chatsDirectPhoneSearchHint: String = master.chatsDirectPhoneSearchHint
    val authGoogleConfigError: String = master.authGoogleConfigError
    val authWithPhoneBtn: String = master.authWithPhoneBtn
    val authPhoneTitle: String = master.authPhoneTitle
    val authPhoneSendCodeBtn: String = master.authPhoneSendCodeBtn
    val authPhoneCodeHint: String = master.authPhoneCodeHint
    val authPhoneVerifyBtn: String = master.authPhoneVerifyBtn
    val authPhoneResendBtn: String = master.authPhoneResendBtn
    val authPhoneCodeSentNotice: String = master.authPhoneCodeSentNotice
    val authPhoneVerifyPhoneFirstNotice: String = master.authPhoneVerifyPhoneFirstNotice
    val chatRoomEditMsgAction: String = master.chatRoomEditMsgAction
    val chatRoomEditedBadge: String = master.chatRoomEditedBadge
    val chatRoomSaveEditBtn: String = master.chatRoomSaveEditBtn
    val reelsVideoUrlLabel: String = master.reelsVideoUrlLabel
    val reelsVideoUrlHint: String = master.reelsVideoUrlHint
    val reelsPublishUrlBtn: String = master.reelsPublishUrlBtn
    val reelsInvalidVideoUrlError: String = master.reelsInvalidVideoUrlError
    val reelsPublishedSuccessMsg: String = master.reelsPublishedSuccessMsg
    val reelsOptionalUrlToggle: String = master.reelsOptionalUrlToggle
    val phoneBoundToEmailNotice: String = master.phoneBoundToEmailNotice
    val phoneBoundBadge: String = master.phoneBoundBadge
    val phoneFoundBadge: String = master.phoneFoundBadge
    val phoneOnboardingMandatoryNote: String = master.phoneOnboardingMandatoryNote
    val phoneSearchDirectBadge: String = master.phoneSearchDirectBadge
    val phoneChooseCountryTitle: String = master.phoneChooseCountryTitle
    val phoneSearchCountryPlaceholder: String = master.phoneSearchCountryPlaceholder
    val phoneFormatDisclosureNote: String = master.phoneFormatDisclosureNote
    val phoneConfirmLabel: String = master.phoneConfirmLabel
    val phoneMismatchError: String = master.phoneMismatchError
    val phoneAlreadyInUseError: String = master.phoneAlreadyInUseError
    val phoneAvailabilityCheckError: String = master.phoneAvailabilityCheckError
    val phoneSearchInvalidNumberFeedback: String = master.phoneSearchInvalidNumberFeedback
    val reelsNotInterestedBtn: String = feature.reelsNotInterestedBtn
    val reelsNotInterestedFeedback: String = feature.reelsNotInterestedFeedback
    val settingsExportDataBtn: String = master.settingsExportDataBtn
    val settingsExportDataSuccess: String = master.settingsExportDataSuccess

    override fun equals(other: Any?): Boolean =
        other is ImiStrings && core == other.core && feature == other.feature && master == other.master

    override fun hashCode(): Int {
        var result = core.hashCode()
        result = 31 * result + feature.hashCode()
        result = 31 * result + master.hashCode()
        return result
    }
}

object ImiTranslations {
    fun get(language: AppLanguage): ImiStrings = when (language) {
        AppLanguage.ARABIC -> ImiTranslationsAr.strings
        AppLanguage.ENGLISH -> ImiTranslationsEn.strings
        AppLanguage.FRENCH -> ImiTranslationsFr.strings
        AppLanguage.SPANISH -> ImiTranslationsOther.spanish
        AppLanguage.GERMAN -> ImiTranslationsOther.german
        AppLanguage.TURKISH -> ImiTranslationsOther.turkish
    }
}

val LocalAppStrings = compositionLocalOf { ImiTranslations.get(AppLanguage.ARABIC) }
val LocalAppLanguage = compositionLocalOf { AppLanguage.ARABIC }
