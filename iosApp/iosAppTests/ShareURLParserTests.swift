import XCTest
@testable import ShareExtension

final class ShareURLParserTests: XCTestCase {
    func testExtractsURLFromText() {
        XCTAssertEqual(
            ShareURLParser.firstURL(in: "Listen: https://open.spotify.com/album/abc123?si=x now"),
            "https://open.spotify.com/album/abc123?si=x",
        )
    }

    func testAcceptsOnlySupportedSources() {
        XCTAssertTrue(ShareURLParser.isSupportedSource("https://open.spotify.com/album/abc"))
        XCTAssertTrue(ShareURLParser.isSupportedSource("spotify:track:abc"))
        XCTAssertTrue(ShareURLParser.isSupportedSource("https://music.youtube.com/watch?v=abc"))
        XCTAssertTrue(ShareURLParser.isSupportedSource("https://www.youtube.com/playlist?list=PL1"))
        XCTAssertTrue(ShareURLParser.isSupportedSource("listenbrainz:user"))
        XCTAssertTrue(ShareURLParser.isSupportedSource("https://listenbrainz.org/playlist/abc"))
        XCTAssertFalse(ShareURLParser.isSupportedSource("https://youtu.be/abc"))
        XCTAssertFalse(ShareURLParser.isSupportedSource("https://open.spotify.com/artist/abc"))
    }

    func testPendingSharesDeduplicateAndEncode() {
        let updated = ShareURLParser.pendingShares(base: ["a"], appending: "b")
        XCTAssertEqual(updated, ["a", "b"])
        let data = ShareURLParser.encodePending(updated)!
        XCTAssertEqual(ShareURLParser.decodePending(data), ["a", "b"])
        XCTAssertEqual(ShareURLParser.pendingShares(base: ["a"], appending: "a"), ["a"])
    }
}
