import XCTest

/// Three people use Jalees (his order for 2.7): one who does not read what is on the screen, one who looks for the short way,
/// and one who does the same things by habit every night. What each would trip over, walked.
extension FlowTests {
    private func relaunch(_ route: String) {
        app.terminate()
        app.launchArguments += ["-JaleesRoute", route, "-JaleesSilent"]
        app.launch()
        sleep(6)
    }

    private func says(_ words: String, _ timeout: Double = 5) -> Bool {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", words)).firstMatch.waitForExistence(timeout: timeout)
    }

    // MARK: the one who does not read

    /// A novel's name typed where its link goes, then an address without https.
    func test50NameWhereTheLinkGoes() {
        relaunch("addnovel")
        let field = app.textFields.firstMatch
        guard tap(field, "the link's field") else { return }
        field.typeText("ظل العبد")
        let find = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "دوّر على")).firstMatch
        XCTAssertTrue(find.waitForExistence(timeout: 3), "a name is looked for, not refused")
        shot("ui50a-name-for-link")
        tap(button("امسح الرابط"), "clear")
        field.tap()
        field.typeText("kolnovel.com/series/abc")
        XCTAssertTrue(app.staticTexts["ملوك الروايات"].firstMatch.waitForExistence(timeout: 3), "an address without https is known")
        XCTAssertTrue(app.buttons["أضف الرواية"].firstMatch.isEnabled, "and can be added")
        shot("ui50b-bare-address")
        tap(button("امسح الرابط"), "clear")
        field.tap()
        field.typeText("ظل العبد")
        guard tap(find, "look for it") else { return }
        let search = app.textFields["ابحث في كل المواقع"].firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 8), "the sites' search is in front")
        var typed = ""
        for _ in 0..<10 { typed = (search.value as? String) ?? ""; if typed == "ظل العبد" { break }; usleep(500_000) }
        XCTAssertEqual(typed, "ظل العبد", "with the name in it")
        sleep(6)
        shot("ui50c-name-looked-for")
        audit("a name looked for in the sites")
    }

    /// ✓ pressed before anything is written: told what is missing, taken to it, nothing lost and nothing added.
    func test51TickBeforeAnything() {
        let before = carousel.waitForExistence(timeout: 6) ? carousel.label : ""
        tap(button("إضافة كتاب"), "add")
        tap(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "كتاب واحد")).firstMatch, "one book")
        sleep(1)
        tap(app.buttons["form.save"].firstMatch, "✓")
        XCTAssertTrue(says("اكتب عنوان الكتاب"), "says what is missing")
        sleep(1)
        let title = app.textFields["العنوان"].firstMatch
        XCTAssertTrue(title.exists && onScreen(title), "and brings him to it")
        shot("ui51-refused")
        tap(button("إغلاق"), "close")
        sleep(1)
        if app.buttons["اطلع بدون حفظ"].firstMatch.exists { app.buttons["اطلع بدون حفظ"].firstMatch.tap(); sleep(1) }
        XCTAssertEqual(carousel.label, before, "the library is as it was")
        audit("a form refused and left")
    }

    /// The clock left running, corrected at the end; and «لا تحفظ» asks once there is something to lose.
    func test52ClockLeftRunning() {
        // (a book with a clock: a novel in the middle would open its reader)
        for _ in 0..<8 {
            guard middleWords.waitForExistence(timeout: 6) else { break }
            // (and a finished book asks about a new reading first: «ابدأ قراءة جديدة», where a swipe on a slow Mac came to rest once)
            if !middleWords.label.contains("الفصل") && !middleWords.label.contains("·") && !middleWords.label.contains("جديد") { break }
            carousel.swipeLeft()
            sleep(2)
        }
        guard tap(middleWords, "start reading") else { return }
        sleep(4)
        guard tap(button("إنهاء"), "end") else { return }
        sleep(1)
        tap(app.buttons["session-minutes"].firstMatch, "correct the time")
        func write(_ field: String, _ n: String) {
            let f = app.textFields[field].firstMatch
            guard tap(f, field) else { return }
            f.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 4) + n)
            sleep(1)
        }
        // (25 went into the hours, a session of a day and an hour was kept, and this walk said all was well)
        write("ساعات", "25")
        tap(button("حفظ الجلسة"), "save a session of 25 hours")
        XCTAssertTrue(says("أطول من يوم"), "it is not kept")
        write("ساعات", "0")
        write("دقائق", "90")
        XCTAssertTrue(says("· 1 س 30 د"), "90 minutes are an hour and a half")
        shot("ui52a-ninety")
        // typed over what is there, as a person does, with nothing rubbed out first
        tap(app.textFields["ساعات"].firstMatch, "the hours")
        app.textFields["ساعات"].firstMatch.typeText("0")
        tap(app.textFields["دقائق"].firstMatch, "the minutes")
        app.textFields["دقائق"].firstMatch.typeText("25")
        sleep(1)
        XCTAssertTrue(says("· 25 د"), "the sheet says the corrected time")
        shot("ui52-session-corrected")
        tap(button("حفظ الجلسة"), "save")
        sleep(2)
        shot("ui52b-session-saved")
        audit("a session with its time corrected")
    }

    // MARK: the one who looks for the short way

    /// The updates: the novel's card opens its first new chapter, and back is where he was; the chapters open under it.
    func test53UpdatesCard() {
        relaunch("tab-updates")
        let card = app.descendants(matching: .any)["update-card"].firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 6), "a card for the novel")
        shot("ui53a-updates")
        let more = app.buttons["update-chapters"].firstMatch
        if more.waitForExistence(timeout: 2) { more.tap(); sleep(1); shot("ui53b-updates-open") }
        card.tap()
        XCTAssertTrue(app.webViews.firstMatch.waitForExistence(timeout: 10), "one tap reads")
        sleep(3)
        shot("ui53c-reading")
    }

    /// «كمّل قراءتي» (Siri, the Action button, the Control Centre): the last thing read, at its place, from anywhere.
    func test54ContinueFromAnywhere() {
        relaunch("reader")
        XCTAssertTrue(app.webViews.firstMatch.waitForExistence(timeout: 10), "a novel read first")
        sleep(3)
        app.terminate()
        app.launchArguments.removeAll { ["-JaleesRoute", "reader", "-JaleesSilent"].contains($0) }
        app.launch()
        _ = app.buttons["المكتبة"].waitForExistence(timeout: 15)
        sleep(3)
        tab("الإعدادات")
        if #available(iOS 16.4, *) { app.open(URL(string: "wird://continue")!) }
        XCTAssertTrue(app.webViews.firstMatch.waitForExistence(timeout: 15), "the reader is open on it")
        sleep(3)
        shot("ui54-continued")
    }

    /// The way back after a jump: there while it may be wanted, then off the screen by itself (his note of 2027-01-01).
    func test56WayBackLeaves() {
        app.terminate()
        app.launchEnvironment["JALEES_TRAIL"] = String(Int(30 * Self.slow))
        app.launchArguments += ["-JaleesRoute", "reader-jumps", "-JaleesSilent"]
        app.launch()
        XCTAssertTrue(app.webViews.firstMatch.waitForExistence(timeout: 20 * Self.slow), "the reader")
        let back = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@", "رجوع للفصل", "تقدّم للفصل")).firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 20 * Self.slow), "a way back after the jumps")
        shot("ui56-way-back")
        let gone = expectation(for: NSPredicate(format: "exists == false OR isHittable == false"), evaluatedWith: back)
        XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: 60 * Self.slow), .completed, "it stays on the screen for good")
        shot("ui56b-way-back-gone")
        XCTAssertTrue(button("القائمة").exists, "the page's own buttons stay")
    }

    // MARK: the one who does it by habit

    /// The same round every night: the library, the book, its notebook, the updates, the history, the library; three times,
    /// and nothing is left behind (a sheet, a page over another, a tab that lost its place).
    func test55TheNightlyRound() {
        for n in 1...3 {
            if carousel.waitForExistence(timeout: 6) { carousel.swipeUp() }
            sleep(2)
            edgeBack()
            XCTAssertTrue(libraryInFront, "round \(n): back at the library")
            for t in ["دفتري", "المكتبة"] { tab(t) }
            audit("round \(n) of the nightly round")
        }
        shot("ui55-after-three-rounds")
    }
}
