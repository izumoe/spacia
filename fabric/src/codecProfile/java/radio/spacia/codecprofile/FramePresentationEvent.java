package radio.spacia.codecprofile;

import jdk.jfr.Enabled;
import jdk.jfr.Event;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;
import jdk.jfr.Threshold;

@Name("radio.spacia.FramePresentation")
@Enabled(true)
@Threshold("0 ns")
@StackTrace(false)
public final class FramePresentationEvent extends Event {}
