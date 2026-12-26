package dev.observatory.probe;

/** Android CallLog type values; never collapses rejection into a missed call. */
final class CallPresentation {
 static String label(int kind){
  switch(kind){case 1:return "Incoming";case 2:return "Outgoing";case 3:return "Missed";
   case 4:return "Voicemail";case 5:return "Rejected";case 6:return "Blocked";case 7:return "Answered elsewhere";default:return "Other";}
 }
 static int glyph(int kind){
  switch(kind){case 1:return UiGlyph.CALL_IN;case 2:return UiGlyph.CALL_OUT;case 3:return UiGlyph.CALL_MISSED;
   case 4:return UiGlyph.CALL_VOICEMAIL;case 5:return UiGlyph.CALL_REJECTED;case 6:return UiGlyph.CALL_BLOCKED;case 7:return UiGlyph.CALL_EXTERNAL;default:return UiGlyph.CALL_OTHER;}
 }
 static boolean attention(int kind){return kind==3||kind==5||kind==6;}
}
