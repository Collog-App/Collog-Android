package live.collog.app.shared.services.api

import java.io.File
import kotlinx.serialization.serializer

/** iOS `CollogAPI`. 경로·메서드·본문이 같다. Apple 로그인 대신 Google 로그인을 쓴다. */
class CollogApi(val client: CollogApiClient) {

    suspend fun googleLoginChallenge(): LoginChallenge =
        client.send(
            ApiEndpoint(
                path = "/v1/auth/google/challenge",
                method = HttpMethod.POST,
                requiresAuth = false,
                timeoutSeconds = 10,
            ),
        )

    suspend fun loginWithGoogle(idToken: String, challengeId: String, name: String?): TokenResponse =
        client.send(
            ApiEndpoint(
                path = "/v1/auth/google",
                method = HttpMethod.POST,
                body = body(GoogleLoginBody(idToken = idToken, challengeId = challengeId, name = name)),
                requiresAuth = false,
            ),
        )

    suspend fun kakaoLoginChallenge(): LoginChallenge =
        client.send(
            ApiEndpoint(
                path = "/v1/auth/kakao/challenge",
                method = HttpMethod.POST,
                requiresAuth = false,
                timeoutSeconds = 10,
            ),
        )

    suspend fun loginWithKakao(idToken: String, challengeId: String): TokenResponse =
        client.send(
            ApiEndpoint(
                path = "/v1/auth/kakao",
                method = HttpMethod.POST,
                body = body(KakaoLoginBody(idToken = idToken, challengeId = challengeId)),
                requiresAuth = false,
            ),
        )

    suspend fun requestOtp(phone: String, role: String, name: String) {
        client.sendRaw(
            ApiEndpoint(
                path = "/v1/auth/otp/request",
                method = HttpMethod.POST,
                body = body(OtpRequestBody(phone, role, name)),
                requiresAuth = false,
            ),
        )
    }

    suspend fun verifyOtp(phone: String, code: String): TokenResponse =
        client.send(
            ApiEndpoint(
                path = "/v1/auth/otp/verify",
                method = HttpMethod.POST,
                body = body(OtpVerifyBody(phone, code)),
                requiresAuth = false,
            ),
        )

    /** Android는 FCM 토큰 하나를 [token]·[voipToken]·[pushToken]에 같이 넣는다(서버가 플랫폼으로 발송 경로를 고른다). */
    suspend fun registerDevice(
        token: String,
        voipToken: String?,
        callNotificationsEnabled: Boolean = true,
        pushToken: String? = null,
        reportNotificationsEnabled: Boolean = true,
    ): DeviceCreated =
        client.send(
            ApiEndpoint(
                path = "/v1/devices",
                method = HttpMethod.POST,
                body = body(
                    DeviceCreateBody(
                        platform = "ANDROID",
                        token = token,
                        voipToken = voipToken,
                        callNotificationsEnabled = callNotificationsEnabled,
                        pushToken = pushToken,
                        reportNotificationsEnabled = reportNotificationsEnabled,
                    ),
                ),
            ),
        )

    suspend fun members(familyId: String): List<FamilyMember> = familyMembers(familyId).members

    suspend fun families(): List<FamilySummary> =
        client.send<FamiliesResponse>(ApiEndpoint(path = "/v1/families")).families

    suspend fun familyMembers(familyId: String): FamilyMembersResponse =
        client.send(ApiEndpoint(path = "/v1/families/$familyId/members"))

    /** 가족이 없는 사람의 첫 초대 전에 부른다. 이미 가족이 있으면 그 가족을 돌려준다. */
    suspend fun createFamily(): String =
        client.send<FamilyCreated>(ApiEndpoint(path = "/v1/families", method = HttpMethod.POST)).familyId

    /** 대기 중 초대는 구성원 누구나, 연결된 구성원은 가족을 만든 사람 또는 본인이 지운다(204). */
    /** [pendingOnly]는 「초대 취소」: 그 사이 상대가 수락했으면 서버가 아무것도 지우지 않고 409로 답한다. */
    suspend fun removeFamilyMember(familyId: String, memberId: String, pendingOnly: Boolean = false) {
        client.sendRaw(
            ApiEndpoint(
                path = "/v1/families/$familyId/members/$memberId",
                method = HttpMethod.DELETE,
                query = if (pendingOnly) listOf("pendingOnly" to "true") else emptyList(),
            ),
        )
    }

    suspend fun dailyQuestions(parentId: String): List<ApiQuestion> =
        client.send<DailyQuestionsResponse>(ApiEndpoint(path = "/v1/parents/$parentId/daily-questions")).questions

    /** 내 오늘 할 일(가족과 공유하지 않는다). 추천이 먼저, 직접 적은 것이 뒤. */
    suspend fun todos(): TodosResponse = client.send(ApiEndpoint(path = "/v1/todos"))

    /** 제목은 공백을 뗀 1~100자. 열린 할 일이 100개면 409, 비었거나 길면 422. */
    suspend fun createTodo(title: String): Todo =
        client.send(ApiEndpoint(path = "/v1/todos", method = HttpMethod.POST, body = body(TodoCreateBody(title))))

    suspend fun setTodoDone(id: String, done: Boolean): Todo =
        client.send(ApiEndpoint(path = "/v1/todos/$id", method = HttpMethod.PATCH, body = body(TodoDoneBody(done))))

    /** 추천은 그날 숨기고 직접 적은 것은 지운다(204). */
    suspend fun deleteTodo(id: String) {
        client.sendRaw(ApiEndpoint(path = "/v1/todos/$id", method = HttpMethod.DELETE))
    }

    suspend fun consentDocument(): ConsentDocument =
        client.send(ApiEndpoint(path = "/v1/consents/document", requiresAuth = false))

    suspend fun submitConsent(
        documentVersion: String,
        agreedItems: List<String>,
        decision: String = "GRANT",
        scrolledToEnd: Boolean = true,
    ): ConsentRecordDto =
        client.send(
            ApiEndpoint(
                path = "/v1/consents",
                method = HttpMethod.POST,
                body = body(
                    ConsentSubmitBody(
                        documentVersion = documentVersion,
                        decision = decision,
                        scrolledToEnd = scrolledToEnd,
                        agreedItems = agreedItems,
                    ),
                ),
            ),
        )

    suspend fun myConsent(): ConsentRecordDto = client.send(ApiEndpoint(path = "/v1/consents/me"))

    suspend fun profile(parentId: String): ProfileDto =
        client.send(ApiEndpoint(path = "/v1/parents/$parentId/profile"))

    /** [concerns]가 null이면 저장된 걱정 내용은 그대로 둔다. */
    suspend fun updateProfile(parentId: String, conditions: List<String>, concerns: String? = null): ProfileDto =
        client.send(
            ApiEndpoint(
                path = "/v1/parents/$parentId/profile",
                method = HttpMethod.PUT,
                body = body(ProfilePutBody(conditions, concerns)),
            ),
        )

    suspend fun createInvitation(familyId: String, name: String, relation: String): InvitationDto =
        client.send(
            ApiEndpoint(
                path = "/v1/families/$familyId/invitations",
                method = HttpMethod.POST,
                body = body(InvitationCreateBody(name, relation)),
            ),
        )

    suspend fun resendInvitation(invitationId: String): InvitationDto =
        client.send(ApiEndpoint(path = "/v1/invitations/$invitationId/resend", method = HttpMethod.POST))

    suspend fun acceptInvitation(code: String): InvitationAccepted =
        client.send(
            ApiEndpoint(
                path = "/v1/invitations/accept",
                method = HttpMethod.POST,
                body = body(InvitationAcceptBody(code)),
            ),
        )

    suspend fun calls(parentId: String, from: String? = null, to: String? = null): List<CallSummaryDto> {
        val query = buildList {
            from?.let { add("from" to it) }
            to?.let { add("to" to it) }
        }
        return client.send<CallsResponse>(ApiEndpoint(path = "/v1/parents/$parentId/calls", query = query)).calls
    }

    suspend fun report(parentId: String, period: String = "WEEKLY", date: String? = null): ReportDto {
        val query = buildList {
            add("period" to period)
            date?.let { add("date" to it) }
        }
        return client.send(ApiEndpoint(path = "/v1/parents/$parentId/reports", query = query))
    }

    /** 최근 [days]일의 응급 안내. 무료도 열린다(공유를 껐으면 403, 옛 서버는 404). */
    suspend fun safetyNotices(parentId: String, days: Int = 14): List<SafetyNoticeDto> =
        client.send<SafetyNoticesResponse>(
            ApiEndpoint(path = "/v1/parents/$parentId/safety-notices", query = listOf("days" to days.toString())),
        ).safetyNotices

    /** 변화 신호(최신순). [filter] ALL·PROMOTED 는 무료면 402, ACUTE 는 요금제와 상관없이 열린다. 공유를 껐으면 403. */
    suspend fun signals(parentId: String, filter: String): List<SignalDto> =
        client.send<SignalsResponse>(
            ApiEndpoint(path = "/v1/parents/$parentId/signals", query = listOf("filter" to filter)),
        ).signals

    /** 직접 기록(날짜 최신순). [from]·[to]는 "YYYY-MM-DD". 공유를 껐으면 403, 옛 서버는 404. */
    suspend fun symptomNotes(parentId: String, from: String, to: String): List<SymptomNoteDto> =
        client.send<SymptomNotesResponse>(
            ApiEndpoint(path = "/v1/parents/$parentId/symptom-notes", query = listOf("from" to from, "to" to to)),
        ).notes

    /** 동의가 없으면 409, 하루 50건이 넘으면 429, 날짜·글이 맞지 않으면 422(모두 서버 문구를 그대로 보인다). */
    suspend fun createSymptomNote(parentId: String, observedOn: String, category: String, text: String): SymptomNoteDto =
        client.send(
            ApiEndpoint(
                path = "/v1/parents/$parentId/symptom-notes",
                method = HttpMethod.POST,
                body = body(SymptomNoteCreateBody(observedOn, category, text)),
            ),
        )

    /** 내가 쓴 메모만 지운다(204). 남의 것이거나 없으면 404. */
    suspend fun deleteSymptomNote(noteId: String) {
        client.sendRaw(ApiEndpoint(path = "/v1/symptom-notes/$noteId", method = HttpMethod.DELETE))
    }

    /** 진료 전 1페이지 요약. [days]는 14·30·90. 리포트처럼 무료면 402, 공유를 껐으면 403, 옛 서버는 404. */
    suspend fun visitSummary(parentId: String, days: Int): VisitSummaryDto =
        client.send(ApiEndpoint(path = "/v1/parents/$parentId/visit-summary", query = listOf("days" to days.toString())))

    suspend fun baselines(parentId: String): List<BaselineDto> =
        client.send<BaselinesResponse>(ApiEndpoint(path = "/v1/parents/$parentId/baseline")).baselines

    suspend fun acousticFeatures(callId: String): AcousticFeaturesDto =
        client.send(ApiEndpoint(path = "/v1/calls/$callId/acoustic-features"))

    suspend fun extraction(callId: String): ExtractionDto =
        client.send(ApiEndpoint(path = "/v1/calls/$callId/extraction"))

    suspend fun transcript(callId: String): TranscriptDto =
        client.send(ApiEndpoint(path = "/v1/calls/$callId/transcript"))

    suspend fun createCall(calleeId: String): CallCreated =
        client.send(ApiEndpoint(path = "/v1/calls", method = HttpMethod.POST, body = body(CallCreateBody(calleeId))))

    suspend fun callStatus(callId: String): CallStatus = client.send(ApiEndpoint(path = "/v1/calls/$callId"))

    suspend fun questionTtsToken(callId: String, questionId: String): QuestionTtsToken =
        client.send(
            ApiEndpoint(path = "/v1/calls/$callId/questions/$questionId/tts-token", method = HttpMethod.POST),
        )

    suspend fun refreshSession(refreshToken: String): TokenResponse =
        client.send(
            ApiEndpoint(
                path = "/v1/auth/refresh",
                method = HttpMethod.POST,
                body = body(RefreshTokenBody(refreshToken)),
                requiresAuth = false,
            ),
        )

    suspend fun logout(refreshToken: String) {
        client.sendRaw(
            ApiEndpoint(
                path = "/v1/auth/logout",
                method = HttpMethod.POST,
                body = body(RefreshTokenBody(refreshToken)),
                requiresAuth = false,
            ),
        )
    }

    suspend fun updatePreferences(marketingOptIn: Boolean): ApiUser =
        client.send(
            ApiEndpoint(
                path = "/v1/account/preferences",
                method = HttpMethod.PATCH,
                body = body(PreferencesBody(marketingOptIn)),
            ),
        )

    suspend fun nicknameAvailability(nickname: String): NicknameAvailability =
        client.send(ApiEndpoint(path = "/v1/account/nickname-availability", query = listOf("nickname" to nickname)))

    /** 가입 정보. 닉네임이 이미 있으면 409, 형식이 틀리면 422. */
    suspend fun updateAccountProfile(nickname: String, gender: String, birthDate: String): ApiUser =
        client.send(
            ApiEndpoint(
                path = "/v1/account/profile",
                method = HttpMethod.PATCH,
                body = body(AccountProfileBody(nickname, gender, birthDate)),
            ),
        )

    /** 내 기록을 볼 수 있는 가족 구성원마다 한 줄. */
    suspend fun sharing(): List<FamilyShare> =
        client.send<SharingBody>(ApiEndpoint(path = "/v1/account/sharing")).shares

    suspend fun updateSharing(shares: List<FamilyShare>): List<FamilyShare> =
        client.send<SharingBody>(
            ApiEndpoint(path = "/v1/account/sharing", method = HttpMethod.PUT, body = body(SharingBody(shares))),
        ).shares

    /** 가족 요금제와 이번 달 분석 사용량. */
    suspend fun entitlement(): EntitlementDto = client.send(ApiEndpoint(path = "/v1/account/entitlement"))

    /** 구매·복원 직후: 서버가 RevenueCat 에서 내 구독을 다시 읽어 저장한 뒤 [entitlement]와 같은 본문을 돌려준다. */
    suspend fun refreshEntitlement(): EntitlementDto =
        client.send(ApiEndpoint(path = "/v1/account/entitlement/refresh", method = HttpMethod.POST))

    /** Google·OTP 계정은 재인증 본문 없이 삭제된다(Apple만 재인증). */
    suspend fun deleteAccount() {
        client.sendRaw(ApiEndpoint(path = "/v1/account", method = HttpMethod.DELETE))
    }

    suspend fun acceptCall(callId: String, requestId: String? = null): CallAccepted =
        client.send(
            ApiEndpoint(
                path = "/v1/calls/$callId/accept",
                method = HttpMethod.POST,
                body = body(CallAcceptBody(requestId)),
            ),
        )

    suspend fun declineCall(callId: String) {
        client.sendRaw(ApiEndpoint(path = "/v1/calls/$callId/decline", method = HttpMethod.POST))
    }

    suspend fun endCall(callId: String) {
        client.sendRaw(ApiEndpoint(path = "/v1/calls/$callId/end", method = HttpMethod.POST))
    }

    suspend fun rawAudioUploadUrl(callId: String, durationSec: Double, sampleRate: Int): RawAudioUpload =
        client.send(
            ApiEndpoint(
                path = "/v1/calls/$callId/raw-audio/upload-url",
                method = HttpMethod.POST,
                body = body(RawAudioUploadBody(contentType = "audio/wav", durationSec = durationSec, sampleRate = sampleRate)),
            ),
        )

    suspend fun uploadRawAudio(file: File, uploadUrl: String) {
        client.upload(file, uploadUrl, contentType = "audio/wav")
    }

    suspend fun completeRawAudio(callId: String, assetId: String) {
        client.sendRaw(
            ApiEndpoint(
                path = "/v1/calls/$callId/raw-audio/complete",
                method = HttpMethod.POST,
                body = body(RawAudioCompleteBody(assetId)),
            ),
        )
    }

    /** 내 건강 앱 연결 상태와 선택 동의 문서. */
    suspend fun healthLink(): HealthLinkStatusDto = client.send(ApiEndpoint(path = "/v1/health/link"))

    /** 동의하고 연결. 문서 판이 바뀌었으면 409 `HEALTH_CONSENT_VERSION_MISMATCH`. */
    suspend fun connectHealthLink(version: String, platform: String = HEALTH_PLATFORM): HealthLinkStatusDto =
        client.send(
            ApiEndpoint(
                path = "/v1/health/link",
                method = HttpMethod.POST,
                body = body(HealthLinkBody(version = version, platform = platform)),
            ),
        )

    /** 연결 끊기(철회). 서버가 저장된 건강 요약을 바로 지운다(204). */
    suspend fun disconnectHealthLink() {
        client.sendRaw(ApiEndpoint(path = "/v1/health/link", method = HttpMethod.DELETE))
    }

    /** 이 기기의 하루 요약 올리기. 연결 상태가 아니면 403 `HEALTH_LINK_REQUIRED`. */
    suspend fun uploadHealthDaily(days: List<HealthDayDto>, platform: String = HEALTH_PLATFORM): HealthDailyUploadResult =
        client.send(
            ApiEndpoint(
                path = "/v1/health/daily",
                method = HttpMethod.PUT,
                body = body(HealthDailyUploadBody(platform = platform, days = days)),
            ),
        )

    /** [from]·[to]는 "YYYY-MM-DD"(최대 62일). */
    suspend fun parentHealthDaily(parentId: String, from: String, to: String): ParentHealthDailyDto =
        client.send(
            ApiEndpoint(
                path = "/v1/parents/$parentId/health/daily",
                query = listOf("from" to from, "to" to to),
            ),
        )

    /** 이용 기록 묶음(50개까지). 서버는 모르는 이름·코드는 버리고 나머지만 받는다(200). */
    suspend fun sendEvents(events: List<AppEventDto>) {
        client.sendRaw(
            ApiEndpoint(path = "/v1/events", method = HttpMethod.POST, body = body(AppEventsBody(events)), timeoutSeconds = 15),
        )
    }

    /** 로그인 전 이용 기록(`onboarding_step` 만, 20개까지). 인증 없이 보낸다. */
    suspend fun sendAnonymousEvents(events: List<AppEventDto>) {
        client.sendRaw(
            ApiEndpoint(
                path = "/v1/events/anonymous",
                method = HttpMethod.POST,
                body = body(AppEventsBody(events)),
                requiresAuth = false,
                timeoutSeconds = 15,
            ),
        )
    }

    private inline fun <reified T> body(value: T): ApiBody<T> = ApiBody(value, serializer<T>())

    companion object {
        const val HEALTH_PLATFORM = "HEALTH_CONNECT"
    }
}

