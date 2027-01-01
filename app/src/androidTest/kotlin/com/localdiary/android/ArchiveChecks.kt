package com.localdiary.android

import android.app.Activity
import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import androidx.room.Room
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.zip.*

class ArchiveChecks : Instrumentation() {
    // UI exercises must not share the user's draft namespace, even if a test is interrupted.
    override fun newApplication(cl: ClassLoader, className: String, context: android.content.Context): android.app.Application {
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences =
                super.getSharedPreferences(if (name in setOf("diary-drafts","drink-art-v1","city-art-v1","recent-record-search","desk-quotes","share-layout")) "checks-$name" else name, mode)
        }
        return super.newApplication(cl, className, isolated)
    }

    private var seedPersonal = false
    private var checkMomentUi = false
    private var checkCalendarUi = false
    private var checkMedia = false
    private var captureComposer = false
    private var checkLiveAddress = false
    private var locationScenario: String? = null
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        val isolated = targetContext.getSharedPreferences("checks-diary-drafts", 0)
        check((targetContext.applicationContext as DiaryApplication).photos.draftPreferences === isolated)
        locationScenario = arguments?.getString("locationScenario")
        if (locationScenario in chatPresetScenarios)
            check(targetContext.packageName.endsWith(".daycheck"))
        if (locationScenario == "coldRead" || locationScenario == "handoffRead") {
            check(targetContext.packageName.endsWith(".daycheck"))
        } else check(isolated.edit().clear().commit())
        checkMomentUi = arguments?.getString("momentUi") == "true"
        checkCalendarUi = arguments?.getString("calendarUi") == "true"
        checkMedia = arguments?.getString("media") == "true"
        captureComposer = arguments?.getString("captureComposer") == "true"
        checkLiveAddress = arguments?.getString("liveAddress") == "true"
        seedPersonal = arguments?.getString("seedPersonal") == "true"
        start()
    }

    override fun onStart() {
        locationScenario?.let { scenario ->
            val report = Bundle()
            val passed = runCatching {
                if(scenario=="diaryFaces"){checkDiaryFaces(targetContext.applicationContext as DiaryApplication);return@runCatching}
                if(scenario in listOf("thoughtChat","readerAlbum","chatOrder","friendRemoval")){verifyDeepUi(navigation=scenario);return@runCatching}
                if(scenario=="flowerCalendar"){ verifyFlowerCalendar(); return@runCatching }
                if(scenario=="groupWindow"){verifyGroupWindow();return@runCatching}
                if(scenario in listOf("profileEditing","visitSearch","collectionSearch","collectionPlace","editorCorners")){verifyDeepUi(navigation=scenario);return@runCatching}
                if(scenario=="topicSelection"){verifyTopicSelection();return@runCatching}
                if(scenario=="topicSelectionUi"){verifyTopicSelectionUi();return@runCatching}
                if(scenario=="quickTopics"){verifyQuickTopics();return@runCatching}
                if(scenario=="compactPhotos"){verifyTimeCapsule(compact=true);return@runCatching}
                if(scenario=="memoryCompare"){verifyTimeCapsule(flashback=true);return@runCatching}
                if(scenario=="compactBooth"){verifyCompactBooth();return@runCatching}
                if(scenario=="boothSource"){verifyBoothSource();return@runCatching}
                if(scenario=="boothRecovery"){verifyBoothRecovery();return@runCatching}
                if(scenario=="boothLinks"){verifyBoothRecovery(links=true);return@runCatching}
                if(scenario=="compareSources"){verifyCompareSources();return@runCatching}
                if(scenario=="comparePrivacy"){verifyCompareCardPrivacy();return@runCatching}
                if(scenario=="soundRefresh"){verifyPhotoSoundRefresh();return@runCatching}
                if(scenario=="viewerRefresh"){verifyViewerRefresh();return@runCatching}
                if(scenario=="compactGaps"){verifyCompactGaps();return@runCatching}
                if(scenario=="compactAlbum"){verifyCompactAlbum();return@runCatching}
                if(scenario=="monthLoading"){verifyMonthLoading();return@runCatching}
                if(scenario=="backupDestination"){verifyBackupDestination();return@runCatching}
                if(scenario=="writingWindow"){verifyWritingWindow();return@runCatching}
                if(scenario=="postcardRecovery"){verifyPostcardRecovery();return@runCatching}
                if(scenario=="shelfJourney"){verifyShelfJourney();return@runCatching}
                if(scenario=="originals"){verifyBackupOriginals();return@runCatching}
                if(scenario=="originalsUi"){verifyBackupOriginalsUi();return@runCatching}
                if(scenario=="personSelectionUi"){verifyPersonSelectionUi();return@runCatching}
                if(scenario=="wishSelectionUi"){verifyWishSelectionUi();return@runCatching}
                if(scenario=="transfers"){verifyTransfers();return@runCatching}
                if(scenario=="storyRestore"){ verifyStoryRestore(); return@runCatching }
                if(scenario=="momentDrafts"){ verifyMomentDrafts(); return@runCatching }
                if(scenario=="morningDrafts"){ verifyIncomingDrafts(); return@runCatching }
                if(scenario=="letterJourney"){ verifyLetterJourney(); return@runCatching }
                if(scenario=="letterSearch"){ verifyLetterSearch(); return@runCatching }
                if(scenario=="backupLongevity"){ verifyBackupLongevity(); return@runCatching }
                if(scenario=="peopleJourney"){ verifyConveniences(peopleJourney=true); return@runCatching }
                if(scenario=="compactMedia"){ verifyConveniences(compactMedia=true); return@runCatching }
                if(scenario=="mediaShelf"){ verifyConveniences(mediaShelf=true); return@runCatching }
                if(scenario=="wishDate"){ verifyWishDate(); return@runCatching }
                if(scenario=="wishDateUi"){ verifyWishDateUi(); return@runCatching }
                if(scenario=="searchRefinements"){ verifySearchRefinements(targetContext.applicationContext as DiaryApplication); return@runCatching }
                if(scenario=="tray"){ verifyTray(); return@runCatching }
                if(scenario=="trayMiddle"){ verifyTray(middle=true); return@runCatching }
                if(scenario in listOf("timelineDays","springArt","profileReturn","navigation","navigationOffline","compactCalendar","healthNotes","avatarSize","extras","avatarPacks","avatarThoughts","homeGuide","faceBirthday")){ verifyDeepUi(navigation=scenario); return@runCatching }
                if(scenario=="teaArt"){ verifyTray(artOnly=true); return@runCatching }
                if(scenario=="teaDraw"){ verifyTray(drawOnly=true); return@runCatching }
                if(scenario=="delights"){ verifyTray(delights=true); return@runCatching }
                if(scenario=="newFeatures"){ verifyNewFeatures(); return@runCatching }
                if(scenario=="amapSettings"){ verifyAmapSettings(targetContext); return@runCatching }
                if(scenario=="littleJoy"){verifyLittleJoy();return@runCatching}
                if(scenario=="yearFriends"){verifyYearFriends();return@runCatching}
                if (scenario == "allUpgrades") {
                    val app = targetContext.applicationContext as DiaryApplication
                    val versions = context.assets.list("com.localdiary.android.data.DiaryDatabase").orEmpty()
                        .mapNotNull { it.removeSuffix(".json").toIntOrNull() }.sorted()
                    check(versions.isNotEmpty() && versions == (1..versions.last()).toList())
                    for (version in versions.dropLast(1)) {
                        try { verifyJournalUpgrade(app, version) }
                        catch (failure: Exception) { error("Upgrade from $version failed: $failure") }
                    }
                    return@runCatching
                }
                if(scenario=="showcase"){verifyShowcase();return@runCatching}
                if(scenario=="newYear"){verifyDeepUi(newYear=true);return@runCatching}
                if(scenario=="cardStamps"){verifyCardStamps();return@runCatching}
                if(scenario=="capsule"){verifyTimeCapsule();return@runCatching}
            if(scenario=="friendDates"){verifyFriendsAndWeather();return@runCatching}
                if(scenario=="weather"){verifyDiaryWeather();return@runCatching}
                if(scenario=="coldWrite" || scenario=="coldRead"){verifyColdDraft(scenario=="coldRead");return@runCatching}
                if(scenario=="visitDaysUi" || scenario=="calendarVisits"){verifyDeepUi(navigation=scenario);return@runCatching}
                if(scenario=="visitLinks"){verifyVisitLinks();return@runCatching}
                if(scenario=="visitLinksUi" || scenario=="ongoingUi"){verifyDeepUi(navigation=scenario);return@runCatching}
                if(scenario=="visitState"){verifyVisitState();return@runCatching}
                if(scenario=="rotateDiary"){verifyWriteRotation(RecordKind.Diary);return@runCatching}
                if(scenario=="rotateConflict"){verifyWriteRotation(RecordKind.Diary, conflicting = true);return@runCatching}
                if(scenario=="draftWindows"){verifyDraftWindows();return@runCatching}
                if(scenario=="diaryDraftDates"){verifyDiaryDraftDates();return@runCatching}
                if(scenario=="flashbackQuotes"){verifyDeepUi(navigation=scenario);return@runCatching}
                if(scenario=="visitEditing"){verifyVisitEditing();return@runCatching}
                if(scenario=="rotateQuick"){verifyWriteRotation(RecordKind.Thought);return@runCatching}
                if(scenario=="rotateMeal"){verifyWriteRotation(RecordKind.Food);return@runCatching}
                if(scenario=="longWriting"){verifyLongWriting();return@runCatching}
                if(scenario=="privateShare"){verifyPrivateShare();return@runCatching}
                if(scenario=="storyExcerpt"){verifyStoryExcerpt();return@runCatching}
                if(scenario=="excerptUi"){verifyExcerptUi();return@runCatching}
                if(scenario=="offlineHtmlViewer"){verifyOfflineHtmlViewer();return@runCatching}
                if(scenario=="printReview"){verifyPrintReview();return@runCatching}
                if(scenario=="shareMask"){verifyShareMask();return@runCatching}
                if(scenario=="compactTray"){verifyCompactTray();return@runCatching}
                if(scenario=="damagedRestore"){verifyDamagedDraftRestore();return@runCatching}
                if(scenario=="partialUi"){verifyTransferUi(onlyGaps=true);return@runCatching}
                if(scenario=="partialDrafts"){verifyPartialDrafts();return@runCatching}
                if(scenario=="damagedDrafts"){verifyDamagedDrafts();return@runCatching}
                if(scenario=="saveHandoff"){verifySaveHandoff();return@runCatching}
                if(scenario=="handoffWrite" || scenario=="handoffRead"){verifyHandoffRestart(scenario=="handoffRead");return@runCatching}
                if(scenario=="openDraftRestore"){verifyOpenDraftRestore();return@runCatching}
                if(scenario=="drinkHistory"){verifyDrinkHistory();return@runCatching}
                if(scenario=="storageUi"){verifyStorageUi();return@runCatching}
                if(scenario=="storySource"){verifyStorySource();return@runCatching}
                if(scenario=="incomingShare"){verifyIncomingShare();return@runCatching}
                if(scenario=="incomingShareUi"){verifyIncomingShareUi();return@runCatching}
                if(scenario=="shareFailure"){verifyIncomingShareUi(missing=true);return@runCatching}
                if(scenario=="bookPages"){verifyBookPages();return@runCatching}
                if(scenario=="mapLayout"){verifyMapLayout();return@runCatching}
                if(scenario=="cardReview"){verifyCardReview();return@runCatching}
                if(scenario=="cardReviewUi"){verifyCardReviewUi();return@runCatching}
                if(scenario=="cardScope"){verifyCardReviewUi(pageChoice=true);return@runCatching}
                if(scenario=="cardWords"){verifyCardReviewUi(wordSelection=true);return@runCatching}
                if(scenario=="draftRepair"){verifyDraftRepair();return@runCatching}
                if(scenario=="repairUi"){verifyRepairUi();return@runCatching}
                if(scenario=="calendarClock"){verifyCalendarClock();return@runCatching}
                if(scenario=="momentRollover"){verifyMomentRollover();return@runCatching}
                if(scenario=="pickerState"){verifyPickerState();return@runCatching}
                if(scenario=="storageClaims"){verifyStorageClaims();return@runCatching}
                if(scenario=="storyChoicesUi"){verifyStoryChoicesUi();return@runCatching}
                if(scenario=="storyWords"){verifyStoryChoicesUi(wordsOnly=true);return@runCatching}
                if(scenario=="storyPhotos"){verifyStoryChoicesUi(photosOnly=true);return@runCatching}
                if(scenario=="mapPlayback"){verifyMapPlayback();return@runCatching}
                if(scenario=="storyChoices"){verifyStoryChoices();return@runCatching}
                if(scenario=="postcardPrivacy"){verifyPostcardPrivacy();return@runCatching}
                if(scenario=="photoBatches"){verifyPhotoBatches();return@runCatching}
                if(scenario=="draftRecovery"){verifyDraftRecovery();return@runCatching}
                if(scenario=="draftSources"){verifyDraftSources();return@runCatching}
                if(scenario=="recordCommit"){verifyRecordCommit();return@runCatching}
                if(scenario=="commentRecovery"){verifyCommentRecovery();return@runCatching}
                if(scenario=="commentSafety"){verifyCommentSafety();return@runCatching}
                if(scenario=="compactChat"){verifyCompactChat();return@runCatching}
                if(scenario=="historyMediaRestore"){verifyHistoryMediaRestore();return@runCatching}
                if(scenario=="chatMemory"){verifyChatMemory();return@runCatching}
                if(scenario=="conversationSession"){verifyConversationSession();return@runCatching}
                if(scenario=="followupIdentity"){verifyFollowupIdentity();return@runCatching}
                if(scenario=="restoredDraftMedia"){verifyRestoredDraftMedia();return@runCatching}
                if(scenario=="editorSession"){verifyEditorSession();return@runCatching}
                if(scenario=="compactDrink"){verifyCompactDrink();return@runCatching}
                if(scenario=="restoredQuotes"){verifyRestoredMomentQuotes();return@runCatching}
                if(scenario=="photoBookmark"){verifyPhotoBookmarks();return@runCatching}
                if(scenario=="nightUi"){ verifyNightReview();return@runCatching }
                if(scenario=="tempData"){ verifyTemperatureData(); return@runCatching }
                if(scenario=="tempUi"){ verifyDrinkMotion(true); return@runCatching }
                if(scenario=="drinkMotion"){ verifyDrinkMotion(); return@runCatching }
                if(scenario=="foodPhotos"){ verifyDrinkMotion(attachments=true); return@runCatching }
                if(scenario=="annualUi"){ verifyAnniversaryUi();return@runCatching }
                if(scenario=="chatLayouts"){ runBlocking { checkChatLayouts(targetContext.assets) };return@runCatching }
                if(scenario=="speakers"){ verifyConveniences(speakers=true);return@runCatching }
                if(scenario=="chatSeries"){verifyConveniences(speakers=true,series=true);return@runCatching}
                if(scenario=="connections"){verifyConveniences(connections=true);return@runCatching}
                if(scenario=="linkRecovery"){ verifyConveniences(recovery=true);return@runCatching }
                if(scenario=="shortcuts"){ verifyConveniences(shortcuts=true);return@runCatching }
                if(scenario=="expression"){ verifyConveniences(expression=true);return@runCatching }
                if(scenario=="ease"){ verifyConveniences();return@runCatching }
                if(scenario=="polish"){ verifyConveniences(polish=true);return@runCatching }
                if(scenario=="creative"){ verifyConveniences(creative=true);return@runCatching }
                if(scenario=="annualLunar"){ verifyAnniversaryUi(lunarOnly=true);return@runCatching }
                if(scenario=="pocketArt"){renderPocketGallery();return@runCatching}
                if(scenario=="pocketWeb"){checkPocketPage();return@runCatching}
                if(scenario=="annualArt"){ renderAnniversaries();return@runCatching }
                if(scenario=="mochiSheets"){ verifyMochiSheets(); return@runCatching }
                if(scenario=="mochiAssets"){ buildMochiResources(); return@runCatching }
                if(scenario=="roundArt"){ renderRoundArt(); return@runCatching }
                if(scenario=="transferUi"){ verifyTransferUi();return@runCatching }
                if(scenario=="captureOrder"){ verifyCaptureOrder();return@runCatching }
                if(scenario=="summarySections"){ verifySummarySections();return@runCatching }
                if(scenario=="foodMonth"){ verifyFoodMonth();return@runCatching }
                if(scenario=="mixedCatalog"){ verifyMixedCatalog();return@runCatching }
                if(scenario=="mixedTray"){ verifyTransferUi(onlyMixed=true);return@runCatching }
                if(scenario=="albumPreview"){ verifyTransferUi(onlyPreview=true);return@runCatching }
                if(scenario=="albumRefresh"){ verifyTransferUi(onlyRefresh=true);return@runCatching }
                if(scenario=="filePreview"){ verifyTransferUi(onlyFilePreview=true);return@runCatching }
                if(scenario=="photoHold"){verifyPhotoHold();return@runCatching}
                if(scenario=="collectionGestures"){verifyCollectionGestures();return@runCatching}
                if(scenario in chatPresetScenarios || scenario in listOf("chatReaders","shortOptions","chatReturn","scanNamesakes")){verifyDeepUi(navigation=scenario);return@runCatching}
                if(scenario=="inlineGestures"){verifyInlineGestures();return@runCatching}
                if(scenario=="menuArt"){verifyMenuArt();return@runCatching}
                if(scenario=="albumDrag"){ verifyTransferUi(onlyDrag=true);return@runCatching }
                if(scenario=="albumEdges"){ verifyTransferUi(onlyEdges=true);return@runCatching }
                if(scenario=="draftAlbum"){ verifyTransferUi(onlyDraftAlbum=true);return@runCatching }
                if(scenario=="extrasUi"){ verifyJournalExtrasUi();return@runCatching }
                if(scenario=="journalExtras"){ verifyJournalExtras();return@runCatching }
                if(scenario=="backupSession"){ verifyBackupSession();return@runCatching }
                if(scenario=="editorMedia"){ verifyEditorMedia();return@runCatching }
                if(scenario=="restoredRoster"){ verifyRestoredRoster();return@runCatching }
                if(scenario=="arrivalUi"){ verifyArrivalUi(); return@runCatching }
                if(scenario=="littleMoments"){ renderLittleMoments(); return@runCatching }
                if(scenario=="motionTest"){ verifyMochiMotion(); return@runCatching }
                if(scenario=="motionMovie"){ renderMotionMovie(targetContext.cacheDir); return@runCatching }
                if(scenario=="saveMoment"){ verifySaveMoment(); return@runCatching }
                if(scenario=="reviewData"){ verifyReviewData(); return@runCatching }
                if(scenario=="reviewUi"){ verifyDeepUi(review=true); return@runCatching }
                if(scenario=="lifeYear") {
                    verifyLifeYear()
                    return@runCatching
                }
                if(scenario=="dailyExtras") {
                    verifyMemories(true)
                    return@runCatching
                }
                if(scenario=="memories") {
                    verifyMemories()
                    return@runCatching
                }
                if (scenario in listOf("deepUi","visitPages","secondaryActions")) {
                    verifyDeepUi(scenario == "visitPages", scenario == "secondaryActions")
                    return@runCatching
                }
                if (scenario == "composerSpace") {
                    verifyComposerSpace()
                    return@runCatching
                }
                if (scenario == "conversationMentions") {
                    verifyConversationMentions()
                    return@runCatching
                }
                if (scenario == "revisit") {
                    verifyRevisit()
                    return@runCatching
                }
                if (scenario == "avatars") {
                    verifyPersonAvatars()
                    return@runCatching
                }
                if (scenario == "yearStats" || scenario == "yearPreview") {
                    verifyYearStats(scenario=="yearPreview")
                    return@runCatching
                }
                if (scenario == "photoGaps") {
                    verifyPhotoGaps()
                    return@runCatching
                }
                if (scenario == "typingViewport") {
                    verifyTypingViewport()
                    return@runCatching
                }
                if (scenario == "recordFollowups") {
                    runBlocking { verifyRecordFollowups() }
                    return@runCatching
                }
                if (scenario == "saveSafety") {
                    verifySaveSafety()
                    return@runCatching
                }
                if (scenario == "newDraft") {
                    verifySearchDayNavigation(draftOnly = true)
                    return@runCatching
                }
                if (scenario == "draftLocation") {
                    verifySearchDayNavigation(locationDraft = true)
                    return@runCatching
                }
                if (scenario == "restoreChoices") {
                    runBlocking { verifyRestoreChoices() }
                    return@runCatching
                }
                if (scenario == "moveBlock") {
                    verifyBlockMoves()
                    return@runCatching
                }
                if (scenario == "momentCitation") {
                    verifyMomentCitation()
                    return@runCatching
                }
                if (scenario == "searchDay") {
                    verifySearchDayNavigation()
                    return@runCatching
                }
                if (scenario == "recordSearch") {
                    verifyRecordSearch()
                    return@runCatching
                }
                if (scenario == "annualDates") {
                    val app = targetContext.applicationContext as DiaryApplication
                    val dates = listOf(AnnualDate("anniversary", "相识", 2, 6), AnnualDate("birthday", "我的生日", 2, 6),
                        AnnualDate("leap", "闰日", 2, 29))
                    val day = LocalDate.of(2027, 2, 6)
                    val marks = calendarOccasions(day.minusDays(5), 28, dates)
                    check(marks.getValue(day).map { it.name } == listOf("我的生日", "相识", "春节")) { marks.toString() }
                    check(marks.getValue(day.plusDays(14)).single().name == "元宵节" && marks.size == 3)
                    val eve = LocalDate.of(2026, 2, 16)
                    val newYear = calendarOccasions(eve, 3, emptyList())
                    check(newYear.getValue(eve).single().name == "除夕" && newYear.getValue(eve.plusDays(1)).single().name == "春节")
                    check(calendarOccasions(LocalDate.of(2021, 11, 30), 1, emptyList()).isEmpty())
                    check(calendarOccasions(LocalDate.of(2022, 11, 30), 1, emptyList()).values.single().single().name == "ChatGPT 的生日")
                    check(calendarOccasions(LocalDate.of(2028, 2, 29), 1, dates).values.single().single().name == "闰日")
                    val fixed = calendarOccasions(LocalDate.of(2027, 1, 1), 365, emptyList())
                    check(fixed.mapValues { it.value.single().name } == mapOf(
                        LocalDate.of(2027, 1, 1) to "元旦", day to "春节", LocalDate.of(2027, 5, 1) to "劳动节",
                        LocalDate.of(2027, 3, 8) to "妇女节", LocalDate.of(2027, 4, 5) to "清明节",
                        LocalDate.of(2027, 5, 4) to "青年节", LocalDate.of(2027, 5, 9) to "母亲节",
                        LocalDate.of(2027, 6, 1) to "儿童节", LocalDate.of(2027, 6, 20) to "父亲节",
                        LocalDate.of(2027, 8, 1) to "建军节",
                        LocalDate.of(2027, 10, 1) to "国庆节", day.plusDays(14) to "元宵节",
                        LocalDate.of(2027, 10, 31) to "万圣夜", LocalDate.of(2027, 12, 25) to "圣诞节",
                        day.minusDays(1) to "除夕", LocalDate.of(2027, 8, 8) to "七夕", LocalDate.of(2027, 11, 30) to "ChatGPT 的生日",
                        LocalDate.of(2027, 6, 9) to "端午节", LocalDate.of(2027, 9, 15) to "中秋节"))
                    check(calendarOccasions(LocalDate.of(2020, 10, 1), 1, emptyList()).values.single().map { it.name } ==
                        listOf("国庆节", "中秋节"))
                    val source = Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
                    val dest = Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
                    val file = File.createTempFile("dates-", ".zip", app.cacheDir)
                    try {
                        runBlocking {
                            app.database.personal().allDates()
                            dates.forEach { source.personal().save(it) }
                            file.outputStream().use { exportJournal(source, app.photos, it, draftSnapshot=emptyMap<String,String>()) }
                            check(readJournal(dest, app.photos, file, false).dates == 3 && dest.personal().allDates().isEmpty())
                            check(readJournal(dest, app.photos, file, true).dates == 3)
                            check(dest.personal().allDates().toSet() == dates.toSet())
                            check(readJournal(dest, app.photos, file, true).skipped == 3)
                        }
                    } finally { file.delete(); source.close(); dest.close() }
                    return@runCatching
                }
                if (scenario == "mapClusters" || scenario == "amapClusters") {
                    verifyMapClusters(scenario == "amapClusters")
                    return@runCatching
                }
                if (scenario == "photoPlaceUi" || scenario == "photoRatioUi") {
                    verifyPhotoPlaceUi(withLocation = scenario == "photoPlaceUi")
                    return@runCatching
                }
                if (scenario == "campus") {
                    val names = (targetContext.applicationContext as DiaryApplication).placeNames
                    runBlocking {
                        check(names.find(22.602, 113.997) == "南方科技大学")
                        check(names.find(22.600, 114.001, detailedOnline = true) == "南方科技大学")
                        check(names.find(22.611, 114.004) != "南方科技大学")
                        check(names.find(22.590, 113.993) == "南方科技大学第二实验小学")
                        check(names.find(22.544935, 113.951128) == "华润万象天地")
                        check(names.find(22.525875, 113.930405) == "腾讯滨海大厦")
                        check(names.find(22.53751, 113.968610) == "世界之窗")
                        check(names.find(22.59302, 113.96821) == "学苑大道")
                    }
                    val response = JSONObject("""{"status":"1","regeocode":{"addressComponent":{"district":"南山区","streetNumber":{"street":"学苑大道"}},"aois":[{"name":"校园外的学校","distance":"21","type":"141201"},{"name":"测试大学","distance":"0","type":"141201"}]}}""")
                    check(addressLabel(response) == "测试大学")
                    response.getJSONObject("regeocode").getJSONArray("aois").remove(1)
                    check(addressLabel(response) == "南山区 · 学苑大道")
                    return@runCatching
                }
                val launch = targetContext.packageManager.getLaunchIntentForPackage(targetContext.packageName)!!
                val foreground = startActivitySync(launch)
                try {
                    val fix = runBlocking { currentDevicePlace(targetContext) }
                    when (scenario) {
                        "off" -> check(fix.point == null && "已关闭" in fix.hint)
                        "network" -> {
                            val point = checkNotNull(fix.point) { fix.hint }
                            check(kotlin.math.abs(point.lat - 22.60991) < 0.001 &&
                                kotlin.math.abs(point.lon - 114.02967) < 0.001)
                        }
                        else -> error("Unknown location scenario")
                    }
                } finally { runOnMainSync { foreground.finish() } }
            }
            report.putString("location", passed.exceptionOrNull()?.stackTraceToString() ?: "PASS $scenario")
            finish(if (passed.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, report)
            return
        }
        if (checkCalendarUi) {
            verifyCalendarOverflow()
            return
        }
        val result = Bundle()
        val app = targetContext.applicationContext as DiaryApplication
        if (seedPersonal) {
            try {
                runBlocking { addPersonalPreviewSamples(app.database) }
                result.putString("samples","Four diaries and two people available")
                finish(Activity.RESULT_OK,result)
            } catch(e: Exception) {
                result.putString("failure",android.util.Log.getStackTraceString(e))
                finish(Activity.RESULT_CANCELED,result)
            }
            return
        }
        val root = File(app.cacheDir, "journal-tests-" + UUID.randomUUID()).apply { mkdirs() }
        val ctx = object : ContextWrapper(app) {
            override fun getFilesDir() = root
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences(root.name + name, mode)
        }
        val photos = LocalPhotos(ctx)
        fun db() = Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
        val source = db()
        val dest = db()
        val rollback = db()
        val key = "qa-" + UUID.randomUUID()
        var status = Activity.RESULT_CANCELED
        try {
            val personalSource = db()
            val personalTarget = db()
            try { runBlocking { verifyPersonalArchive(root, photos, personalSource, personalTarget) } }
            finally { personalSource.close(); personalTarget.close() }
            result.putString("personal", "PASS people, links, visits, reports and backup round trip")
            if (checkMedia) {
                runBlocking { verifyMediaArchive(root, photos, source, dest, File(app.cacheDir, "media-test-input.mp4")) }
                result.putString("media", "video, audio, motion range, playback, PDF and backup restore passed")
            }
            if (app.getSharedPreferences("basemap",0).getBoolean("amap-consent",false)) {
                com.amap.api.maps.MapsInitializer.updatePrivacyShow(app,true,true)
                com.amap.api.maps.MapsInitializer.updatePrivacyAgree(app,true)
                val coords = AmapCoordinates(app)
                val searchPoint = amapToMapPoint(22.60991, 114.02967)
                val pin = coords.project(searchPoint)
                fun meters(y: Double, x: Double, toY: Double, toX: Double): Float {
                    val distance = FloatArray(1)
                    android.location.Location.distanceBetween(y,x,toY,toX,distance)
                    return distance[0]
                }
                val searchError = meters(22.60991,114.02967,pin.latitude,pin.longitude)
                check(searchError < 20f) { "Search coordinate mismatch: " + searchError }
                result.putFloat("Search marker difference (m)",searchError)
                for (point in listOf(searchPoint,LakeCenter,MacauCenter,Place(51.5072,-0.1276))) {
                    val stored = coords.unproject(coords.project(point))
                    check(meters(stored.lat,stored.lon,point.lat,point.lon) < 2f)
                }
            }
            runBlocking {
                if (checkLiveAddress) {
                    // Public Shenzhen North station, independent of the device's GPS or saved diaries.
                    val address = nearbyAddress((app.applicationContext as DiaryApplication).amapKeys.web, amapToMapPoint(22.60991, 114.02967))
                    result.putString("Shenzhen address", checkNotNull(address) { "Public address lookup returned no label" })
                }
                val parts = JSONObject().put("district","南山区")
                val nearby = JSONObject().put("name","测试书店").put("distance","18")
                val response = JSONObject().put("status","1").put("regeocode",JSONObject()
                    .put("addressComponent",parts).put("pois",JSONArray().put(nearby)))
                check(addressLabel(response) == "南山区 · 测试书店附近")
                parts.put("streetNumber",JSONObject().put("street","学府路").put("number",JSONArray()))
                nearby.put("distance", 90)
                check(addressLabel(response) == "南山区 · 学府路")
                val addressRow = Thought("address-case",1234,"Asia/Shanghai","测试",latitude=22.5,longitude=114.0)
                val dao = dest.thoughts()
                dao.save(addressRow)
                check(dao.refineName(addressRow.id, 22.5, 114.0, null, "学府路") == 1)
                dao.save(addressRow.copy(placeName="我选的地点"))
                check(dao.refineName(addressRow.id, 22.5, 114.0, null, "异步地址") == 0)
                check(dao.find(addressRow.id)?.placeName == "我选的地点")
                dao.delete(addressRow.id)
                val jpg = File(root,"source.jpg")
                val bitmap = Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.rgb(168,187,168))
                    val paint=android.graphics.Paint().apply { color=Color.rgb(82,115,105) }
                    android.graphics.Canvas(this).drawCircle(235f,72f,50f,paint)
                }
                jpg.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG,90,it) }
                val ref = jpg.inputStream().use(photos::importOriginal)
                val prefs = photos.draftPreferences
                val draftZip = File(root, "drafts.zip")
                val draftRef = photos.stageDraftPhotos(listOf(ref)).single()
                val body = JSONObject().put("body", "写到这里").put("photos", JSONArray(listOf(draftRef)))
                    .put("day", 1).put("moods", JSONArray()).put("photoOffsets", JSONArray(listOf(2)))
                val chat = JSONObject().put("day", 1).put("items", JSONObject().put("new-chat",
                    JSONObject().put("name", "林").put("scene", "微信").put("input", "还没发").put("mine", true).put("lines", JSONArray())))
                val note = JSONObject().put("photos", JSONArray(listOf(draftRef, ref))).put("body", "碎碎念").put("source", ref)
                prefs.edit().putString("new-diary/test",body.toString()).putString("chats/new-diary/test",chat.toString())
                    .putString("quick", note.toString()).commit()
                val draftHistory = ctx.getSharedPreferences("draft-backup-test",0)
                val store = DiaryDrafts(photos)
                draftZip.outputStream().use { writeCompleteBackup(source, photos, it, draftHistory) }
                val exportedDrafts = JSONObject(draftHistory.getString("draftBaseline", null)!!)
                check(exportedDrafts.length() == 2)
                check(draftSignatures(prefs.all).all { (id, hash) -> exportedDrafts.getString(id) == hash })
                store.writeMoment("quick", note.put("body", "继续写"))
                val changed = draftSignatures(prefs.all)
                check(changed.filter { (id, value) -> exportedDrafts.getString(id) != value }.keys == setOf("quick"))
                store.writeMoment("quick", note)
                check(draftSignatures(prefs.all) == changed)
                val summaries = draftSummaries(prefs.all, emptyMap())
                check(summaries.size == 2 && summaries.first().let { it.key == "quick" && it.preview == "继续写" })
                check(java.nio.file.Files.isSameFile(photos.readableFile(draftRef).toPath(), photos.original(ref).toPath()))
                store.clear("new-diary/test")
                check(!prefs.contains("chats/new-diary/test") && photos.readableFile(draftRef).exists())
                store.clear("quick")
                check(prefs.all.isEmpty() && !photos.readableFile(draftRef).exists() && photos.original(ref).isFile)
                val sole = photos.stageDraftPhotos(listOf(ref)).single()
                store.write("new-diary/sole", 1, "删除这份", listOf(sole), emptyList(), null)
                store.clear("new-diary/sole")
                check(!photos.readableFile(sole).exists() && photos.original(ref).readBytes().contentEquals(jpg.readBytes()))
                val temporarySource = jpg.inputStream().use(photos::importOriginal)
                val aliases = photos.stageDraftPhotos(listOf(temporarySource, temporarySource))
                photos.remove(temporarySource)
                val retained = photos.readableFile(aliases.first())
                check(!photos.original(temporarySource).exists() && retained.readBytes().contentEquals(jpg.readBytes()))
                photos.discardDraftPhoto(aliases.first())
                check(photos.readableFile(aliases.last()).exists())
                photos.discardDraftPhoto(aliases.last())
                check(!retained.exists())
                app.deleteSharedPreferences(root.name + "draft-backup-test")
                result.putString("draft box", "shared storage, permanent record intact, discard, resume order and backup changes passed")
                val preview = readJournal(dest, photos, draftZip, false)
                check(preview.drafts == 2 && preview.draftImages == 3 && prefs.all.isEmpty())
                check(readJournal(dest, photos, draftZip, true) == preview)
                check(readJournal(dest, photos, draftZip, true).let { it.drafts == 0 && it.skipped == 2 })
                val restoredBody = JSONObject(prefs.getString("new-diary/test",null)!!)
                val restoredQuick = JSONObject(prefs.getString("quick",null)!!)
                check(restoredBody.photoOffsets() == listOf(2) && restoredBody.getString("body") == "写到这里")
                check(prefs.getString("chats/new-diary/test",null) == chat.toString())
                check(restoredQuick.getString("source") == restoredQuick.strings("photos").last())
                val restoredRefs = restoredBody.strings("photos") + restoredQuick.strings("photos")
                check(restoredRefs.toSet().size == 3 && restoredRefs.map(photos::readableFile).distinct().size == 1)
                restoredRefs.forEach {
                    check(photos.readableFile(it).readBytes().contentEquals(jpg.readBytes()))
                    photos.discardDraftPhoto(it)
                }
                prefs.edit().clear().commit()
                result.putString("draft migration", "2 drafts, 3 photo placements, chat, preview, duplicate restore")
                if (checkMomentUi) {
                    checkScreenshotConversation(app.assets)
                    result.putString("conversation","offline Chinese OCR, bubble grouping, speakers, inline editing and reconstruction")
                    val refs = List(4) { jpg.inputStream().use(photos::importOriginal) }
                    verifyMomentEditor(photos,refs,key,captureComposer)
                    result.putString("moment UI","one record inserted; scrolled to fourth photo; source and second record preserved")
                }
                val day = LocalDate.of(2026,11,12)
                val diary=DiaryEntry("fixture-d",day.toEpochDay(),1234,"周末🌤","散步。\n\n咖啡。",placeGroup="group",latitude=22.5,longitude=114.0,placeName="公园",photos=listOf(ref),moods=listOf("happy"),photoOffsets=listOf(3))
                val notes=DiaryPhotoLayout.from("甲乙丙",emptyList(),emptyList()).insert(0,1,listOf("A","B")).insert(2,1,listOf("C"))
                check(notes.runs==listOf("甲","","乙","丙") && notes.offsets==listOf(1,1,2))
                check(notes.move(0,3,1).photos==listOf("B","C","A"))
                check(notes.remove(1).body=="甲乙丙")
                check(DiaryPhotoLayout.from("旧日记",listOf("p"),emptyList()).runs==listOf("旧日记",""))
                val base = DiaryPhotoLayout.from("之前之后", emptyList(), emptyList())
                val inserted = base.insertMoment(0,2,"14:32","第一行\n\n第二行",listOf("A","B","C"),UUID.randomUUID())
                val reopened = DiaryPhotoLayout.from(inserted.body,inserted.photos,inserted.offsets)
                val group = reopened.pieces().filterIsInstance<DiaryPiece.Moment>().single()
                check(group.refs == listOf("A","B","C") && group.text == "第一行\n\n第二行")
                check(group.mood == null)
                for (mood in thoughtMoods) {
                    val withMood = base.insertMoment(0,2,"14:32","窗边",listOf("A"),UUID.randomUUID(),mood.id)
                    val saved = DiaryPhotoLayout.from(withMood.body,withMood.photos,withMood.offsets)
                    val quote = saved.pieces().filterIsInstance<DiaryPiece.Moment>().single()
                    check(quote.mood == mood.id && quote.refs == listOf("A") && saved.removeMoment(quote) == base)
                }
                check(reopened.removeMoment(group) == base)
                check(reopened.body.diaryPreview() == "之前\n第一行\n\n第二行\n之后")
                val second = reopened.insertMoment(group.lastRun,group.until,"18:00","",listOf("D"),UUID.randomUUID())
                val groups = second.pieces().filterIsInstance<DiaryPiece.Moment>()
                check(groups.map { it.refs } == listOf(listOf("A","B","C"),listOf("D")))
                val textOnly = base.insertMoment(0,2,"06:00","晨跑",emptyList(),UUID.randomUUID())
                check(textOnly.pieces().filterIsInstance<DiaryPiece.Moment>().single().text == "晨跑")
                result.putString("moment insertion","caret, multiline text, separate galleries, photo-only, text-only, reopening, removal")
                val mergedBody = "周末🌤\n" + diary.markdown
                val mergedOffsets = listOf("周末🌤\n散步。".length)
                check(mergeDiaryTitle("晨光", "# 晨光\r\n正文", listOf(6)) == DiaryContent("晨光\r\n正文", listOf(4)))
                val moment=Thought("fixture-t",0,"America/Los_Angeles","窗边",placeGroup="group",photos=listOf(ref))
                val food=Thought("fixture-f",1234,"Asia/Shanghai","少糖",true,FoodDetails(FoodKind.Drink,"店","拿铁",drinkTemperature=com.localdiary.android.data.DrinkTemperature.LessIce),mood="relaxed")
                source.diaries().save(diary); source.thoughts().save(moment); source.thoughts().save(food)
                val now = System.currentTimeMillis()
                val trash = source.trash()
                check(trash.trashDiary(diary.id, now) == 1)
                check(trash.trashThought(moment.id, now) == 1 && trash.trashThought(food.id, now) == 1)
                check(source.diaries().inYear(day.year).isEmpty() && source.thoughts().snapshot().isEmpty())
                val history = app.getSharedPreferences("test-history-"+key,0)
                try {
                    val hidden = File(root,"active-only.zip")
                    val stamp = writeCompleteBackup(source,photos,hidden.outputStream(),history)
                    check(history.getLong("lastCompleteExport",0) == stamp)
                    check(readJournal(dest,photos,hidden,false) == ArchiveCount(0,0,0,0,hasReading=true))
                    val brokenOut = object : java.io.OutputStream() {
                        override fun write(value: Int) { throw java.io.IOException("simulated storage failure") }
                    }
                    check(runCatching { writeCompleteBackup(source,photos,brokenOut,history) }.isFailure)
                    check(history.getLong("lastCompleteExport",0) == stamp)
                } finally { app.deleteSharedPreferences("test-history-"+key) }
                check(trash.restore(diary.id,true,now) && trash.restore(moment.id,false,now) && trash.restore(food.id,false,now))
                check(source.diaries().find(diary.id) == diary && source.thoughts().find(moment.id) == moment && source.thoughts().find(food.id) == food)
                check(photos.original(ref).readBytes().contentEquals(jpg.readBytes()))
                val expiringPhoto = jpg.inputStream().use(photos::importOriginal)
                val old = now - retentionMillis
                source.diaries().save(diary.copy(id="expired-diary",photos=listOf(ref,expiringPhoto),deletedAt=old))
                source.thoughts().save(moment.copy(id="expired-thought",deletedAt=old))
                source.thoughts().save(food.copy(id="still-recoverable",deletedAt=old+60000))
                check(!trash.restore("expired-diary",true,old))
                source.purgeExpired(photos, now)
                check(source.diaries().find("expired-diary") == null && source.thoughts().find("expired-thought") == null)
                check(!photos.original(expiringPhoto).exists() && photos.original(ref).exists())
                check(source.thoughts().find("still-recoverable")?.deletedAt == old+60000)
                val baselineHistory = app.getSharedPreferences("baseline-"+key, 0)
                try {
                    writeCompleteBackup(source, photos, File(root,"baseline.zip").outputStream(), baselineHistory)
                    val baseline = JSONObject(baselineHistory.getString("baseline", null)!!)
                    fun changed(d: DiaryEntry, m: Thought, f: Thought) = backupSignatures(listOf(d), listOf(m, f))
                        .count { (id, value) -> baseline.optString(id) != value }
                    check(changed(diary, moment, food) == 0)
                    check(changed(diary.copy(markdown="修改正文"), moment.copy(id="补写旧记录"), food) == 2)
                    check(changed(diary, moment, food.copy(foodDetails = food.foodDetails.copy(drinkName="新饮品"))) == 1)
                } finally { app.deleteSharedPreferences("baseline-"+key) }
                val zip=File(root,"backup.zip")
                zip.outputStream().use { exportJournal(source,photos,it) }
                check(readJournal(dest,photos,zip,false)==ArchiveCount(1,1,1,0,hasReading=true))
                check(dest.diaries().snapshot().isEmpty())
                check(readJournal(dest,photos,zip,true)==ArchiveCount(1,1,1,0,hasReading=true))
                check(readJournal(dest,photos,zip,true)==ArchiveCount(0,0,0,3,hasReading=true))
                val restored=dest.diaries().find(diary.id)!!
                val restoredMoment=dest.thoughts().find(moment.id)!!
                val migrated = diary.copy(title = "", markdown = mergedBody, photoOffsets = mergedOffsets)
                check(restored.copy(photos=listOf(ref)) == migrated)
                migrateDiaryTitles.migrate(source.openHelper.writableDatabase)
                check(source.diaries().find(diary.id) == migrated)
                check(restoredMoment.copy(photos=listOf(ref))==moment)
                check(restored.photos!=restoredMoment.photos && photos.original(restored.photos.single()).readBytes().contentEquals(jpg.readBytes()))
                check(dest.thoughts().find(food.id)==food)
                check(thoughtTime(restoredMoment).toLocalDate()==LocalDate.of(1969,12,31))
                val broken=File(root,"broken.zip")
                ZipFile(zip).use { original -> ZipOutputStream(broken.outputStream()).use { out ->
                    for (part in original.entries()) {
                        out.putNextEntry(ZipEntry(part.name))
                        original.getInputStream(part).use {
                            if(part.name=="journal.json") {
                                val json=JSONObject(it.bufferedReader().readText())
                                json.getJSONArray("records").getJSONObject(2).put("photos",JSONArray().put("photos/missing"))
                                out.write(json.toString().toByteArray())
                            } else it.copyTo(out)
                        }
                        out.closeEntry()
                    }
                } }
                val before=File(root,"photos").list()!!.toSet()
                check(runCatching { readJournal(rollback,photos,broken,true) }.isFailure)
                check(rollback.diaries().snapshot().isEmpty() && rollback.thoughts().snapshot().isEmpty() && before==File(root,"photos").list()!!.toSet())
                val oldDraft = JSONObject().put("title","旧草稿").put("body","正文")
                    .put("photos",JSONArray(listOf(ref))).put("photoOffsets",JSONArray(listOf(1)))
                app.getSharedPreferences("diary-drafts",0).edit().putString(key,oldDraft.toString()).commit()
                repeat(2) {
                    val draft = checkNotNull(DiaryDrafts(app).read(key))
                    check(draft.optString("body") == "旧草稿\n正文" && draft.photoOffsets() == listOf(5))
                    check(draft.strings("photos") == listOf(ref))
                }
                val firstDay = LocalDate.of(day.year, 1, 1)
                val lastDay = firstDay.plusYears(1).minusDays(1)
                suspend fun seed(id: String, date: LocalDate, time: Long) {
                    source.diaries().save(migrated.copy(id=id, epochDay=date.toEpochDay(), createdAt=time))
                }
                seed("outside-before", firstDay.minusDays(1), 0)
                seed("outside-after", lastDay.plusDays(1), 0)
                seed("first", firstDay, 0)
                seed("last-later", lastDay, 789)
                seed("last-earlier", lastDay, 123)
                val selected = source.diaries().inYear(day.year)
                val expected = listOf("first", diary.id, "last-earlier", "last-later")
                check(selected.map { it.id } == expected)
                val annualFile = File(root,"annual.zip")
                annualFile.outputStream().use { exportJournal(source,photos,it,diaryYear=day.year) }
                ZipFile(annualFile).use { archive ->
                    val rows = archive.getInputStream(archive.getEntry("journal.json")).bufferedReader().use { JSONObject(it.readText()).getJSONArray("records") }
                    check(List(rows.length()) { rows.getJSONObject(it).getString("id") } == expected)
                }
                check(readJournal(rollback,photos,annualFile,true) == ArchiveCount(4,0,0,0))
                val face = app.resources.getFont(R.font.noto_serif_sc)
                val annualPdf = File(app.cacheDir,"annual-book-check.pdf")
                annualPdf.outputStream().use { writeDiaryBook(it, selected, photos, face) }
                val annualRenderer = android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(annualPdf,android.os.ParcelFileDescriptor.MODE_READ_ONLY))
                try { check(annualRenderer.pageCount == 4) } finally { annualRenderer.close() }
                val pdf=File(app.cacheDir,"journal-layout-check.pdf")
                pdf.outputStream().use { writeDiaryBook(it, listOf(migrated.copy(markdown=(1..55).joinToString("\n") { n -> "第"+n+"行　在公园散步，回家路上买了一杯燕麦拿铁。" }, photoOffsets=emptyList())), photos, face) }
                // Sample photograph by Rachel Michetti, CC0, from scikit-image.
                val coffee=context.assets.open("sample-coffee.png").use(photos::importOriginal)
                val sample=File(app.cacheDir,"diary-book-sample.pdf")
                val passage=listOf(
                    "雨停的时候，玻璃上还挂着细小的水珠。我挑了靠窗的位子，把原本打算在路上回的消息搁在一旁。",
                    "咖啡端上来，杯沿还挂着一圈浅褐色的细沫。第一口有点烫，于是慢下来，看街对面的人把晾在檐下的伞一把把收走。",
                    "临走前才想起拍照。今天没有什么大事，倒是这半小时，我想留下来。"
                ).joinToString("\n\n")
                val coffeeEntry = migrated.copy(markdown=passage, photos=listOf(coffee), photoOffsets=emptyList(), moods=listOf("calm"), placeName="街角咖啡馆")
                sample.outputStream().use { writeDiaryBook(it, listOf(coffeeEntry), photos, face) }
                File(app.cacheDir,"diary-inline-sample.pdf").outputStream().use {
                    writeDiaryBook(it, listOf(coffeeEntry.copy(photoOffsets=listOf(passage.indexOf("\n\n")))), photos, face)
                }
                val staged=photos.stageDraftPhotos(listOf(ref))
                val kept=mutableListOf<String>()
                photos.save(staged,emptyList()) { kept.addAll(it) }
                staged.forEach(photos::discardDraftPhoto)
                check(photos.original(kept.single()).readBytes().contentEquals(jpg.readBytes()))
                val renderer=android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(pdf,android.os.ParcelFileDescriptor.MODE_READ_ONLY))
                try { check(renderer.pageCount>=2); result.putInt("PDF pages",renderer.pageCount) } finally { renderer.close() }
                dest.diaries().group(diary.id,null)
                check(dest.diaries().find(diary.id)!!.let { it.placeGroup==null && it.latitude==diary.latitude })
            }
            status=Activity.RESULT_OK
            result.putString("result","PASS archive round-trip, preview, duplicate skip, broken backup rollback, trash restore, expiry, backup timestamp, original images, stable group, local dates, drafts and PDF")
        } catch (e: Throwable) { result.putString("failure",android.util.Log.getStackTraceString(e)) }
        finally { app.deleteSharedPreferences(root.name + "draft-attachment-sources"); app.deleteSharedPreferences(root.name + "diary-drafts"); app.deleteSharedPreferences(root.name + "attachment-images"); app.drafts.clear(key); source.close(); dest.close(); rollback.close(); root.deleteRecursively() }
        finish(status,result)
    }
}
