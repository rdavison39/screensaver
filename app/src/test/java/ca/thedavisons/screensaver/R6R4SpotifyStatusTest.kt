package ca.thedavisons.screensaver

import org.junit.Test

class R6R4SpotifyStatusTest {
    private val account="synthetic-account"
    private fun report(status: SpotifySessionStatus, id: String=account) =
        SpotifyOperationReport(status.begin(id),id,{ op,error -> SpotifyOperationProblem(spotifyIssue(error),"${op.label}: ${spotifyIssue(error).label}.") })
    private fun fail(issue: SpotifyIssue): Nothing = throw SpotifyCapabilityFailure(issue,"synthetic operation")
    private fun show(status: SpotifySessionStatus, id: String=account, owned: Boolean=true, renewal: Boolean=false) = status.overlay(id,"",owned,renewal)
    private fun SpotifyOperationReport.success(op: SpotifyOperation) { step(op) {} }
    private fun SpotifyOperationReport.failure(op: SpotifyOperation, issue: SpotifyIssue) { check(!optional(op) { fail(issue) }) }

    @Test fun successfulStartThenShuffleFailureIsNotPlaybackFailure() {
        val status=SpotifySessionStatus(); val r=report(status)
        r.success(SpotifyOperation.START); r.success(SpotifyOperation.READ); r.failure(SpotifyOperation.SHUFFLE,SpotifyIssue.NETWORK)
        check(status.accept(r,account)); check(r.results().first { it.operation==SpotifyOperation.START }.problem==null)
        check(show(status)=="Shuffle preference: could not reach Spotify.")
    }
    @Test fun successfulStartThenRepeatFailureIsNotPlaybackFailure() {
        val status=SpotifySessionStatus(); val r=report(status)
        r.success(SpotifyOperation.START); r.success(SpotifyOperation.SHUFFLE); r.failure(SpotifyOperation.REPEAT,SpotifyIssue.PERMISSION)
        check(status.accept(r,account)); check(show(status)=="Repeat preference: Spotify denied permission.")
    }
    @Test fun playingOrPausedReadClearsOnlyReadFailure() {
        for(playing in listOf(true,false)) {
            val status=SpotifySessionStatus(); val failed=report(status)
            failed.failure(SpotifyOperation.READ,SpotifyIssue.TIMEOUT); check(status.accept(failed,account))
            check(show(status).contains("Playback details"))
            val recovered=report(status)
            val state=recovered.step(SpotifyOperation.READ) { SpotifyPlayback("tv","playlist",playing,"","") }
            check(state.playing==playing && status.accept(recovered,account)); check(show(status).isEmpty())
        }
    }
    @Test fun advisoryReadDoesNotOverrideAcceptedControl() {
        val status=SpotifySessionStatus(); val r=report(status)
        r.success(SpotifyOperation.CONTROL); r.failure(SpotifyOperation.READ,SpotifyIssue.TIMEOUT)
        check(status.accept(r,account)); check(show(status)=="Playback details: timed out.")
        check(r.results().first { it.operation==SpotifyOperation.CONTROL }.problem==null)
    }
    @Test fun controlFailureSurvivesReadAndClearsOnControlSuccess() {
        val status=SpotifySessionStatus(); val failed=report(status)
        failed.failure(SpotifyOperation.CONTROL,SpotifyIssue.NETWORK); check(status.accept(failed,account))
        val refreshed=report(status); refreshed.success(SpotifyOperation.READ); check(status.accept(refreshed,account))
        check(show(status).contains("Playback controls unavailable") && show(status).contains("Last known playback"))
        val recovered=report(status); recovered.success(SpotifyOperation.CONTROL); check(status.accept(recovered,account)); check(show(status).isEmpty())
    }
    @Test fun authorizationFailureSurvivesUnrelatedSuccessfulRead() {
        val status=SpotifySessionStatus(); val r=report(status)
        r.failure(SpotifyOperation.START,SpotifyIssue.AUTH); check(status.accept(r,account))
        val read=report(status); read.success(SpotifyOperation.READ); check(status.accept(read,account))
        check(show(status,renewal=true).contains("authorization needs renewal")); check(show(status).contains("authorization was rejected"))
        status.authorizationRenewed(account); check(show(status).isEmpty())
    }
    @Test fun actualStartConnectionFailureRemainsUntilMatchingSuccess() {
        val status=SpotifySessionStatus(); val r=report(status)
        r.failure(SpotifyOperation.START,SpotifyIssue.NETWORK); check(status.accept(r,account))
        val read=report(status); read.success(SpotifyOperation.READ); check(status.accept(read,account)); check(show(status).contains("Start playlist"))
        val retry=report(status); retry.success(SpotifyOperation.START); check(status.accept(retry,account)); check(show(status).isEmpty())
    }
    @Test fun oldAccountAndStaleWorkCannotReplaceNewerState() {
        val status=SpotifySessionStatus(); val old=report(status); old.failure(SpotifyOperation.CONTROL,SpotifyIssue.NETWORK)
        val latest=report(status,"another"); latest.success(SpotifyOperation.READ); check(status.accept(latest,"another"))
        check(!status.accept(old,"another")); check(show(status,"another").isEmpty())
        val previous=report(status,"another"); previous.failure(SpotifyOperation.READ,SpotifyIssue.NETWORK)
        val newer=report(status,"another"); newer.success(SpotifyOperation.READ); check(status.accept(newer,"another"))
        check(!status.accept(previous,"another")); check(show(status,"another").isEmpty())
    }
    @Test fun accountSwitchDropsOldProblemsButRetainsNewTargetFailure() {
        val status=SpotifySessionStatus(); val old=report(status); old.failure(SpotifyOperation.CONTROL,SpotifyIssue.NETWORK); check(status.accept(old,account))
        val switched=report(status); switched.adoptAccount("another"); switched.failure(SpotifyOperation.TARGET,SpotifyIssue.NO_DEVICE)
        check(status.accept(switched,"another")); check(show(status,"another").contains("TV device setup")); check(!show(status,"another").contains("Playback controls"))
        val target=report(status,"another"); target.success(SpotifyOperation.TARGET); check(status.accept(target,"another")); check(show(status,"another").isEmpty())
    }
    @Test fun closedSessionRejectsAllCallbacks() {
        val status=SpotifySessionStatus(); val pending=report(status); pending.failure(SpotifyOperation.START,SpotifyIssue.AUTH)
        status.close(); check(!status.accept(pending,account)); check(show(status).isEmpty())
    }
    @Test fun preferenceWarningClearsOnlyWhenMatchingPreferenceVerified() {
        val status=SpotifySessionStatus(); val failed=report(status); failed.failure(SpotifyOperation.REPEAT,SpotifyIssue.PERMISSION); check(status.accept(failed,account))
        val refreshed=report(status); refreshed.success(SpotifyOperation.READ); check(status.accept(refreshed,account)); check(show(status).contains("Repeat preference"))
        val verified=report(status); verified.success(SpotifyOperation.READ); verified.confirm(SpotifyOperation.REPEAT); check(status.accept(verified,account)); check(show(status).isEmpty())
    }
    @Test fun ownershipAndIntentionalPauseStillPreventRecovery() {
        val mine=SpotifyPlayback("tv","spotify:playlist:p",false,"","")
        check(!SpotifyRules.canRecover(mine,"tv","spotify:playlist:p",false,2,false))
        check(!SpotifyRules.canRecover(mine,"other","spotify:playlist:p",true,2,false))
        check(!SpotifyRules.canRecover(mine,"tv","spotify:playlist:other",true,2,false))
        check(SpotifyRules.canRecover(mine,"tv","spotify:playlist:p",true,2,false))
    }
    @Test fun diagnosticOnlyContainsSafeCategoriesAndThrottlesRepeats() {
        val secret="token=private123 https://private.example/account/track"; val e=java.io.IOException(secret)
        val line=SpotifyOperationDiagnostics.line(SpotifyOperation.SHUFFLE,e)
        check(line=="operation=SHUFFLE outcome=failed issue=NETWORK class=IOException"); check(!line.contains(secret))
        val events=mutableListOf<String>()
        SpotifyOperationDiagnostics.emit(SpotifyOperation.SHUFFLE,e,100_000L) { events.add(it) }
        SpotifyOperationDiagnostics.emit(SpotifyOperation.SHUFFLE,e,100_100L) { events.add(it) }
        SpotifyOperationDiagnostics.emit(SpotifyOperation.SHUFFLE,null,100_200L) { events.add(it) }
        SpotifyOperationDiagnostics.emit(SpotifyOperation.SHUFFLE,null,106_000L) { events.add(it) }
        check(events.size==2); check(events.last()=="operation=SHUFFLE outcome=accepted")
    }
    @Test fun healthPlaybackAndControlEvidenceRemainIndependent() {
        val evidence=SpotifyEvidence()
        evidence.finish(evidence.begin(account,SpotifySignal.CONTROLS),SpotifyReading("Control denied",1000,SpotifyIssue.PERMISSION))
        evidence.finish(evidence.begin(account,SpotifySignal.PLAYBACK),SpotifyReading("Playing",2000))
        check(evidence.snapshot(account)[SpotifySignal.CONTROLS]?.issue==SpotifyIssue.PERMISSION)
        check(evidence.snapshot(account)[SpotifySignal.PLAYBACK]?.issue==null)
    }
}
