"""Phone Guard listing draft checks: only shape/provenance, not Play approval."""
import json
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]


class PhoneGuardListingTest(unittest.TestCase):
    def test_listing_source_and_gate_authority(self):
        manifest = json.loads((ROOT / "release-kit/manifest.json").read_text(encoding="utf-8"))
        self.assertEqual(manifest["app"]["application_id"], "com.riccardopinato.phoneguard")
        self.assertEqual(manifest["documents"]["store_listing"], "release-kit/PLAY_LISTING_DRAFT.md")
        self.assertIsNone(manifest["links"]["privacy_policy"])
        for key in ("store_listing", "privacy_public", "physical_qa", "fgs_declaration", "play_console"):
            self.assertEqual(manifest["gates"][key]["status"], "NOT_VERIFIED")
            self.assertEqual(manifest["gates"][key]["evidence"], [])

    def test_listings_short_enough_and_without_invented_release(self):
        draft = (ROOT / "release-kit/PLAY_LISTING_DRAFT.md").read_text(encoding="utf-8")
        self.assertIn("SOURCE_ONLY_STORE_LISTING_DRAFT", draft)
        self.assertIn("NON APPROVATA", draft)
        for language, title, short in (("Italiano","Titolo","Descrizione breve"),
                                       ("English","Title","Short description")):
            block = draft.split("## " + language + "\n", 1)[1].split("\n## ", 1)[0]
            m_title = re.search(r"^- " + title + r": (.+)$", block, re.M)
            m_short = re.search(r"^- " + short + r": (.+)$", block, re.M)
            self.assertIsNotNone(m_title)
            self.assertIsNotNone(m_short)
            self.assertLessEqual(len(m_title.group(1)), 30)
            self.assertLessEqual(len(m_short.group(1)), 80)
            self.assertGreater(len(block), 300)

    def test_source_has_android_technical_flags(self):
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        native = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertRegex(gradle, r"targetSdk\\s*=\\s*37")
        self.assertIn("FOREGROUND_SERVICE_SPECIAL_USE", native)
        self.assertIn("ACTIVITY_RECOGNITION", native)


if __name__ == "__main__":
    unittest.main()
