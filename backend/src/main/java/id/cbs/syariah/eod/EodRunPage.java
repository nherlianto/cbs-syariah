package id.cbs.syariah.eod;

import java.util.List;

/** One page of runs, newest first. */
record EodRunPage(List<EodRun> content, int page, int size, long totalElements) {}
