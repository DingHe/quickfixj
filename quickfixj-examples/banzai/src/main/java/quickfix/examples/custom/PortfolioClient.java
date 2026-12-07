package quickfix.examples.custom;

import quickfix.Session;
import quickfix.SessionID;

import quickfix.field.*;
import quickfix.fix44.PortfolioQuery;

public class PortfolioClient {

    public static void queryPortfolio(SessionID sessionID) throws Exception {

        PortfolioQuery request = new PortfolioQuery();

        request.set(new PortfolioReqID("REQ001"));

        request.set(new FundCode("FUND001"));

        request.set(new AssetUnit("ASSET001"));

        request.set(new PortfolioCode("PORT001"));

        request.set(new QueryType('1'));

        request.set(new QueryStartDate("20261201"));

        request.set(new QueryEndDate("20261207"));

        Session.sendToTarget(request, sessionID);
    }

    public static void main(String[] args) {

    }
}